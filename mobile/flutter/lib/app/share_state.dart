import 'dart:async';
import 'dart:io';

import 'package:bonsoir/bonsoir.dart';
import 'package:flutter/widgets.dart';

import '../library/track.dart';
import '../src/rust/api/share.dart';
import 'app_state.dart';

/// The DNS-SD type of a device that can receive tracks (docs/share.md).
const shareServiceType = '_thighhigh-share._tcp';

/// A device seen on the Wi-Fi (Bonjour), paired or not.
@immutable
class NearDevice {
  const NearDevice({
    required this.name,
    required this.shortId,
    required this.os,
    required this.pairing,
    required this.relay,
    required this.addrs,
    required this.compatible,
  });

  final String name;
  final String shortId;

  /// `android`, `ios` or `pc`.
  final String os;

  /// In pairing mode: an unpaired device can be picked (with its code).
  final bool pairing;

  /// Downloads links for others.
  final bool relay;

  /// "ip:port", for the Rust side.
  final List<String> addrs;
  final bool compatible;
}

/// What the receiver shows: the prompt, then the progress, then the result.
enum IncomingStage { prompt, receiving, done }

class Incoming {
  Incoming(this.offer)
    : deadline = DateTime.now().add(const Duration(seconds: 60)),
      stage = offer.needsAnswer
          ? IncomingStage.prompt
          : IncomingStage.receiving;

  final ShareEvent offer;
  final DateTime deadline;
  IncomingStage stage;
  ShareProgress? progress;
  ShareReport? report;
  String? errorKind;
  String? error;

  /// The tracks added (received or already there), for "Voir la playlist".
  String? playlistId;

  BigInt get id => offer.id;
  String get from => offer.device?.name ?? '';
}

/// A link a device downloads for this iPhone (the "relais").
class RelayTask {
  RelayTask(this.url, this.device, this.job);

  final String url;
  final NearDevice device;
  final ShareJob job;
  JobStatus? status;

  /// The track once it arrived.
  String? title;
  bool get over =>
      status?.phase == JobPhase.done || status?.phase == JobPhase.failed;
}

/// Track sharing on the iPhone: the receiver while the app is in the
/// foreground ("Recevoir des morceaux"), Bonjour (announce + browse), the
/// paired devices, the incoming prompt and the relayed downloads.
class ShareState extends ChangeNotifier with WidgetsBindingObserver {
  ShareState({required this.app, required this.dataDir}) {
    app.addListener(_onApp);
    app.settings.addListener(_onSettings);
    _receive = app.settings.receive;
    _name = app.settings.networkName;
  }

  final AppState app;

  /// Key and paired devices (the app's support folder).
  final Directory dataDir;

  ShareHost? _host;
  BonsoirBroadcast? _broadcast;
  BonsoirDiscovery? _discovery;
  StreamSubscription<BonsoirDiscoveryEvent>? _discoverySub;
  Timer? _poll;
  bool _foreground = true;
  late bool _receive;
  late String _name;
  bool _pairingAnnounced = false;
  List<Track>? _knownFor;

  final Map<String, NearDevice> _near = {};
  List<ShareDevice> paired = [];

  /// The transfer the receiver shows, if any.
  Incoming? incoming;

  /// Pairing mode on this iPhone: the code and the seconds left.
  String? pairingCode;
  int pairingLeft = 0;

  /// Set when a device just paired in pairing mode (the sheet closes).
  ShareDevice? justPaired;

  final relays = <RelayTask>[];

  String get dir => dataDir.path;

  /// The receiver's port (tests).
  @visibleForTesting
  int? get port => _host?.port();
  bool get receiving => _host != null;

  /// Visible devices that are compatible.
  List<NearDevice> get near => [
    for (final d in _near.values)
      if (d.compatible) d,
  ];

  bool isPaired(NearDevice d) => paired.any((p) => p.shortId == d.shortId);

  /// For "Envoyer vers…": paired visible devices, then unpaired ones in
  /// pairing mode (docs/share.md, Discovery).
  (List<NearDevice>, List<NearDevice>) pickable({bool relayOnly = false}) {
    final mine = <NearDevice>[];
    final pairing = <NearDevice>[];
    for (final d in near) {
      if (relayOnly && !d.relay) continue;
      if (isPaired(d)) {
        mine.add(d);
      } else if (d.pairing) {
        pairing.add(d);
      }
    }
    return (mine, pairing);
  }

  Future<void> start() async {
    WidgetsBinding.instance.addObserver(this);
    paired = await pairedDevices(dir: dir);
    notifyListeners();
    await _resume();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    // iOS suspends sockets in the background: receive only in the foreground.
    final foreground = state == AppLifecycleState.resumed;
    if (foreground == _foreground) return;
    _foreground = foreground;
    foreground ? _resume() : _suspend();
  }

  Future<void> _resume() async {
    await _startDiscovery();
    if (_receive) await _startHost();
  }

  Future<void> _suspend() async {
    await _stopHost();
    await _stopDiscovery();
  }

  Future<void> _startHost() async {
    if (_host != null) return;
    try {
      final host = await ShareHost.start(
        dir: dir,
        name: _name,
        library_: app.musicDir.path,
      );
      _host = host;
      _knownFor = null;
      _sendKnown();
      await _announce();
      _poll ??= Timer.periodic(
        const Duration(milliseconds: 250),
        (_) => _tick(),
      );
    } catch (e) {
      debugPrint('share: receiver not started: $e');
    }
    notifyListeners();
  }

  Future<void> _stopHost() async {
    final host = _host;
    _host = null;
    _poll?.cancel();
    _poll = null;
    await _quiet(_broadcast?.stop());
    _broadcast = null;
    host?.stop();
    pairingCode = null;
    if (incoming?.stage != IncomingStage.done) incoming = null;
    notifyListeners();
  }

  Future<void> _announce() async {
    final host = _host;
    if (host == null) return;
    await _quiet(_broadcast?.stop());
    final broadcast = BonsoirBroadcast(
      service: BonsoirService(
        name: _name,
        type: shareServiceType,
        port: host.port(),
        attributes: {
          'v': '1',
          'id': host.shortId(),
          'os': 'ios',
          'pair': pairingCode != null ? '1' : '0',
          'relay': '0',
        },
      ),
    );
    _broadcast = broadcast;
    _pairingAnnounced = pairingCode != null;
    try {
      await broadcast.initialize();
      await broadcast.start();
    } catch (e) {
      debugPrint('share: announce failed: $e');
    }
  }

  Future<void> _startDiscovery() async {
    if (_discovery != null) return;
    final discovery = BonsoirDiscovery(type: shareServiceType);
    _discovery = discovery;
    try {
      await discovery.initialize();
      _discoverySub = discovery.eventStream?.listen(_onFound);
      await discovery.start();
    } catch (e) {
      debugPrint('share: discovery failed: $e');
    }
  }

  Future<void> _stopDiscovery() async {
    await _discoverySub?.cancel();
    _discoverySub = null;
    await _quiet(_discovery?.stop());
    _discovery = null;
    _near.clear();
    notifyListeners();
  }

  Future<void> _onFound(BonsoirDiscoveryEvent event) async {
    switch (event) {
      case BonsoirDiscoveryServiceFoundEvent(:final service):
        _discovery?.serviceResolver.resolveService(service);
      case BonsoirDiscoveryServiceResolvedEvent(:final service) ||
          BonsoirDiscoveryServiceUpdatedEvent(:final service):
        await _resolved(service);
      case BonsoirDiscoveryServiceLostEvent(:final service):
        _near.remove(service.name);
        notifyListeners();
      default:
    }
  }

  Future<void> _resolved(BonsoirService service) async {
    final a = service.attributes;
    final id = a['id'] ?? '';
    // This iPhone's own announcement.
    if (id.isEmpty || id == _host?.shortId()) return;
    final addrs = <String>[];
    var hosts = [...service.hostAddresses];
    if (hosts.isEmpty && service.hostname != null) {
      try {
        hosts = [
          for (final a in await InternetAddress.lookup(service.hostname!))
            a.address,
        ];
      } catch (_) {}
    }
    // IPv4 first: link-local IPv6 needs a scope the Rust side doesn't get.
    hosts.sort((x, y) => (x.contains(':') ? 1 : 0) - (y.contains(':') ? 1 : 0));
    for (final h in hosts) {
      if (h.startsWith('fe80')) continue;
      addrs.add(
        h.contains(':') ? '[$h]:${service.port}' : '$h:${service.port}',
      );
    }
    if (addrs.isEmpty) return;
    _near[service.name] = NearDevice(
      name: service.name,
      shortId: id,
      os: a['os'] ?? 'pc',
      pairing: a['pair'] == '1',
      relay: a['relay'] == '1',
      addrs: addrs,
      compatible: a['v'] == '1',
    );
    notifyListeners();
  }

  void _tick() {
    final host = _host;
    if (host == null) return;
    var changed = false;
    for (final e in host.pollEvents()) {
      _onEvent(e);
      changed = true;
    }
    if (pairingCode != null) {
      final p = host.pairing();
      if (p == null) {
        pairingCode = null;
      } else {
        pairingCode = p.code;
        pairingLeft = p.secondsLeft;
      }
      changed = true;
    }
    if (_pairingAnnounced != (pairingCode != null)) unawaited(_announce());
    final current = incoming;
    if (current != null &&
        current.stage == IncomingStage.prompt &&
        DateTime.now().isAfter(
          current.deadline.add(const Duration(seconds: 2)),
        )) {
      incoming = null;
      changed = true;
    }
    if (changed) notifyListeners();
  }

  void _onEvent(ShareEvent e) {
    final current = incoming;
    switch (e.kind) {
      case ShareEventKind.paired:
        justPaired = e.device;
        pairingCode = null;
        _refreshPaired();
      case ShareEventKind.pairingClosed:
        pairingCode = null;
      case ShareEventKind.offer:
        incoming = Incoming(e);
      case ShareEventKind.promptClosed:
        if (current?.id == e.id && current?.stage == IncomingStage.prompt) {
          incoming = null;
        }
      case ShareEventKind.progress:
        if (current?.id == e.id) {
          current!.stage = IncomingStage.receiving;
          current.progress = e.progress;
        }
      case ShareEventKind.received:
        _refreshSoon();
      case ShareEventKind.finished:
        unawaited(_finished(e));
      case ShareEventKind.relay:
        // An iPhone doesn't relay (relay=0): turn it down.
        _host?.answer(id: e.id, accept: false, always: false);
      case ShareEventKind.relayFinished:
    }
  }

  Future<void> _finished(ShareEvent e) async {
    var current = incoming;
    if (current == null || current.id != e.id) {
      // Auto-accepted while nothing was shown (the event came late).
      current = Incoming(e);
    }
    current.stage = IncomingStage.done;
    current.report = e.report;
    current.error = e.error;
    current.errorKind = e.errorKind;
    incoming = current;
    notifyListeners();
    await app.refresh();
    final playlist = e.playlist?.trim();
    final paths = e.report?.paths ?? const [];
    if (playlist != null && playlist.isNotEmpty) {
      final ids = [
        for (final p in paths)
          if (p != null) p.split(Platform.pathSeparator).last,
      ];
      if (ids.isNotEmpty) {
        final existing = app.userPlaylists
            .where((p) => p.name.toLowerCase() == playlist.toLowerCase())
            .firstOrNull;
        if (existing != null) {
          app.playlists.add(existing.id, ids);
          current.playlistId = existing.id;
        } else {
          current.playlistId = app.playlists.create(playlist, ids).id;
        }
      }
    }
    _refreshPaired();
    notifyListeners();
  }

  Timer? _refreshTimer;
  void _refreshSoon() {
    _refreshTimer?.cancel();
    _refreshTimer = Timer(const Duration(seconds: 1), app.refresh);
  }

  Future<void> _refreshPaired() async {
    paired = await pairedDevices(dir: dir);
    notifyListeners();
  }

  // ---- receiver actions ----

  void answer(bool accept, {bool always = false}) {
    final current = incoming;
    if (current == null) return;
    _host?.answer(id: current.id, accept: accept, always: always);
    if (accept) {
      current.stage = IncomingStage.receiving;
    } else {
      incoming = null;
    }
    if (always) _refreshPaired();
    notifyListeners();
  }

  void cancelIncoming() {
    final current = incoming;
    if (current == null) return;
    _host?.cancel(id: current.id);
  }

  void closeIncoming() {
    incoming = null;
    notifyListeners();
  }

  /// Opens pairing mode (needs the receiver: turns it on if off).
  Future<String?> openPairing() async {
    if (_host == null) {
      await _startHost();
    }
    final host = _host;
    if (host == null) return null;
    justPaired = null;
    pairingCode = host.openPairing();
    pairingLeft = 120;
    await _announce();
    notifyListeners();
    return pairingCode;
  }

  void closePairing() {
    _host?.closePairing();
    pairingCode = null;
    // "Recevoir" off: the receiver ran only for the pairing (and nothing
    // is announced while off).
    if (!_receive) {
      unawaited(_stopHost());
    } else {
      unawaited(_announce());
    }
    notifyListeners();
  }

  Future<void> setAutoAccept(ShareDevice d, bool on) async {
    final host = _host;
    if (host != null) {
      host.setAutoAccept(id: d.id, on_: on);
    } else {
      await setDeviceAutoAccept(dir: dir, id: d.id, on_: on);
    }
    await _refreshPaired();
  }

  Future<void> forget(ShareDevice d) async {
    final host = _host;
    if (host != null) {
      host.forget(id: d.id);
    } else {
      await forgetDevice(dir: dir, id: d.id);
    }
    await _refreshPaired();
  }

  // ---- sending ----

  ShareJob send(NearDevice to, List<Track> tracks, {String? playlist}) =>
      ShareJob.send(
        dir: dir,
        addrs: to.addrs,
        name: _name,
        playlist: playlist,
        tracks: [for (final t in tracks) shareTrack(t)],
      );

  /// Asks `to` to download `url`; the task stays in [relays] until cleared.
  RelayTask relay(NearDevice to, String url) {
    final task = RelayTask(
      url,
      to,
      ShareJob.relay(
        dir: dir,
        addrs: to.addrs,
        name: _name,
        url: url,
        library_: app.musicDir.path,
        knownTracks: _known(app.library),
      ),
    );
    relays.insert(0, task);
    _relayTimer ??= Timer.periodic(
      const Duration(milliseconds: 300),
      (_) => _pollRelays(),
    );
    notifyListeners();
    return task;
  }

  Timer? _relayTimer;

  Future<void> _pollRelays() async {
    var running = false;
    for (final r in relays) {
      if (r.over) continue;
      r.status = r.job.status();
      if (r.over) {
        if (r.status!.phase == JobPhase.done) {
          await app.refresh();
          final path = r.status!.paths.whereType<String>().firstOrNull;
          final id = path?.split(Platform.pathSeparator).last;
          r.title = id == null ? null : app.trackById(id)?.title;
          // Already in the library: the device sent nothing.
          r.title ??= r.status!.title.isEmpty ? null : r.status!.title;
        }
      } else {
        running = true;
      }
    }
    if (!running) {
      _relayTimer?.cancel();
      _relayTimer = null;
    }
    notifyListeners();
  }

  void cancelRelay(RelayTask r) => r.job.cancel();

  void clearRelays() {
    relays.removeWhere((r) => r.over);
    notifyListeners();
  }

  // ---- settings and library ----

  void _onSettings() {
    final s = app.settings;
    final nameChanged = s.networkName != _name;
    _name = s.networkName;
    if (s.receive != _receive) {
      _receive = s.receive;
      if (_foreground) _receive ? _startHost() : _stopHost();
    } else if (nameChanged && _host != null) {
      // The name is given to the receiver when it starts.
      _stopHost().then((_) => _startHost());
    }
  }

  void _onApp() => _sendKnown();

  void _sendKnown() {
    final host = _host;
    final tracks = app.tracks;
    if (host == null || tracks == null || identical(tracks, _knownFor)) return;
    _knownFor = tracks;
    unawaited(host.setKnown(tracks: _known(tracks)));
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    app.removeListener(_onApp);
    app.settings.removeListener(_onSettings);
    _suspend();
    _relayTimer?.cancel();
    super.dispose();
  }
}

/// Stopping Bonjour that never started (or is gone) is not an error.
Future<void> _quiet(Future<void>? stop) async {
  try {
    await stop;
  } catch (_) {}
}

ShareTrack shareTrack(Track t) => ShareTrack(
  path: t.path,
  title: t.title,
  artist: t.artist ?? '',
  album: t.album ?? '',
  durationMs: BigInt.from(t.duration?.inMilliseconds ?? 0),
);

List<ShareKnown> _known(List<Track> tracks) => [
  for (final t in tracks)
    ShareKnown(
      path: t.path,
      title: t.title,
      artist: t.artist ?? '',
      durationMs: BigInt.from(t.duration?.inMilliseconds ?? 0),
    ),
];

/// "8,4 Mo", as on Android.
String formatSize(num bytes) {
  if (bytes < 1000 * 1000) {
    return '${(bytes / 1000).ceil()} ko';
  }
  final mb = bytes / (1000 * 1000);
  final text = mb < 10 ? mb.toStringAsFixed(1) : mb.round().toString();
  return '${text.replaceAll('.', ',')} Mo';
}

/// The sender's error texts (docs/share.md table), naming the other device.
String shareErrorText(
  String? kind,
  String device, {
  String? message,
}) => switch (kind) {
  'not_paired' =>
    '$device ne te connaît pas : ouvre Associer un appareil dessus, puis réessaie.',
  'wrong_code' => 'Code incorrect.',
  'code_changed' => "Trop d'essais : un nouveau code est affiché sur $device.",
  'busy' => '$device est déjà en train de recevoir. Réessaie dans un moment.',
  'disabled' => '$device ne reçoit pas de morceaux.',
  'declined' => '$device a refusé.',
  'timeout' => "$device n'a pas répondu.",
  'cancelled' => 'Envoi annulé.',
  'failed' => 'Échec du téléchargement : ${message ?? ''}',
  'too_large' => 'Trop de morceaux (500 au plus) ou fichier trop gros.',
  'io' =>
    "$device n'est plus joignable. Vérifie que vous êtes sur le même Wi-Fi.",
  'protocol' =>
    '$device a une version incompatible : mets les deux applis à jour.',
  _ => message ?? 'Erreur inconnue.',
};
