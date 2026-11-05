use std::collections::{HashMap, HashSet};
use std::path::{Path, PathBuf};
use std::sync::mpsc::{self, Receiver, Sender};
use std::thread;

use color_eyre::Result;
use ratatui::crossterm::event::{KeyCode, KeyEvent, KeyModifiers};
use ratatui::widgets::ListState;

use crate::cast::{self, Broadcast, Browse, Cast, CastEvent, Listen};
use crate::cover::{self, Palette};
use crate::download;
use crate::filter::{self, Field, Filter};
use crate::genre::{self, Job};
use crate::library::{self, Track};
use crate::player::Player;
use crate::tools::{self, Tools};
use crate::visualizer::{Mode, Spectrum};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Focus {
    Library,
    UrlInput,
    /// The filter picker is open over the library.
    Filter,
    /// Asking whether to delete a track.
    ConfirmDelete,
    /// The broadcast dialog (Broadcast / Listen) is open.
    Cast,
}

/// What happens when a track ends.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum Repeat {
    /// Play through the list once.
    #[default]
    Off,
    /// Start the list over after the last track.
    All,
    /// Play the same track again.
    One,
}

impl Repeat {
    pub fn next(self) -> Self {
        match self {
            Repeat::Off => Repeat::All,
            Repeat::All => Repeat::One,
            Repeat::One => Repeat::Off,
        }
    }

    pub fn label(self) -> &'static str {
        match self {
            Repeat::Off => "off",
            Repeat::All => "all",
            Repeat::One => "track",
        }
    }
}

/// A pending deletion, waiting for the user to confirm.
pub struct ConfirmDelete {
    pub path: PathBuf,
    pub title: String,
    /// The highlighted answer; starts on No so a stray Enter deletes nothing.
    pub yes: bool,
}

/// The filter picker: one tab per field, listing that field's values.
pub struct FilterPicker {
    pub field: Field,
    pub values: Vec<(String, usize)>,
    pub state: ListState,
}

/// Messages from background threads to the UI thread.
pub enum AppEvent {
    ToolsStatus(String),
    ToolsReady(Tools),
    ToolsFailed(String),
    DownloadTitle {
        id: usize,
        title: String,
    },
    DownloadProgress {
        id: usize,
        percent: f64,
    },
    DownloadDone {
        id: usize,
        path: PathBuf,
    },
    DownloadFailed {
        id: usize,
        error: String,
    },
    /// The genre model finished a track: Some(genre), None when nothing stood out.
    GenreDetected {
        path: PathBuf,
        result: Result<Option<String>, String>,
    },
    Cast(CastEvent),
}

pub enum ToolsState {
    Preparing(String),
    Ready(Tools),
    Failed(String),
}

pub struct Download {
    pub id: usize,
    pub label: String,
    pub percent: f64,
}

pub struct App {
    pub should_quit: bool,
    pub focus: Focus,
    pub url_input: String,
    pub music_dir: PathBuf,
    pub tracks: Vec<Track>,
    /// Indices into `tracks` shown in the library, after the filter.
    pub visible: Vec<usize>,
    pub filter: Option<Filter>,
    pub picker: Option<FilterPicker>,
    pub confirm: Option<ConfirmDelete>,
    /// Broadcasting or listening on the local network, or choosing to.
    pub cast: Option<Cast>,
    pub repeat: Repeat,
    /// Selection within `visible`.
    pub list_state: ListState,
    pub now_playing: Option<PathBuf>,
    /// None when no audio device could be opened.
    pub player: Option<Player>,
    pub spectrum: Spectrum,
    pub visual: Mode,
    /// Colors of the playing track's cover, used across the UI and animations.
    pub palette: Palette,
    pub status: String,
    pub tools: ToolsState,
    pub downloads: Vec<Download>,
    /// URLs submitted before the tools were ready.
    queued: Vec<String>,
    next_download_id: usize,
    /// Sends tracks to the genre analysis thread, once ffmpeg is ready.
    genre_jobs: Option<Sender<Job>>,
    /// Tracks sent for genre analysis and not reported back yet.
    analyzing: HashSet<PathBuf>,
    /// Tracks already analysed this session, so `g` doesn't redo them.
    analyzed: HashSet<PathBuf>,
    /// Detected genres waiting to be written: the file is playing, and
    /// rewriting its tags under ffmpeg could make playback stutter.
    unsaved_genres: HashMap<PathBuf, String>,
    tx: Sender<AppEvent>,
    rx: Receiver<AppEvent>,
}

impl App {
    pub fn new() -> Result<Self> {
        let music_dir = library::music_dir()?;
        let tracks = library::scan(&music_dir)?;
        let mut list_state = ListState::default();
        if !tracks.is_empty() {
            list_state.select(Some(0));
        }
        let (tx, rx) = mpsc::channel();
        let (player, status) = match Player::new() {
            Ok(player) => (
                Some(player),
                format!("Music folder: {}", music_dir.display()),
            ),
            Err(err) => (None, format!("No audio output available: {err}")),
        };
        let app = Self {
            should_quit: false,
            focus: Focus::Library,
            url_input: String::new(),
            status,
            music_dir,
            visible: (0..tracks.len()).collect(),
            tracks,
            filter: None,
            picker: None,
            confirm: None,
            cast: None,
            repeat: Repeat::default(),
            list_state,
            now_playing: None,
            player,
            spectrum: Spectrum::new(),
            visual: Mode::default(),
            palette: Palette::default(),
            tools: ToolsState::Preparing("Looking for yt-dlp and ffmpeg…".into()),
            downloads: Vec::new(),
            queued: Vec::new(),
            next_download_id: 0,
            genre_jobs: None,
            analyzing: HashSet::new(),
            analyzed: HashSet::new(),
            unsaved_genres: HashMap::new(),
            tx,
            rx,
        };
        app.prepare_tools();
        Ok(app)
    }

    fn prepare_tools(&self) {
        let tx = self.tx.clone();
        thread::spawn(move || {
            let report = |msg: String| {
                let _ = tx.send(AppEvent::ToolsStatus(msg));
            };
            let event = match tools::ensure(&report) {
                Ok(tools) => AppEvent::ToolsReady(tools),
                Err(err) => AppEvent::ToolsFailed(err.to_string()),
            };
            let _ = tx.send(event);
        });
    }

    /// Applies everything the background threads reported since the last frame.
    pub fn process_events(&mut self) {
        self.advance_when_finished();

        while let Ok(event) = self.rx.try_recv() {
            match event {
                AppEvent::ToolsStatus(msg) => self.tools = ToolsState::Preparing(msg),
                AppEvent::ToolsReady(tools) => {
                    self.genre_jobs =
                        Some(genre::spawn_worker(tools.ffmpeg.clone(), self.tx.clone()));
                    self.tools = ToolsState::Ready(tools);
                    for url in std::mem::take(&mut self.queued) {
                        self.start_download(url);
                    }
                }
                AppEvent::ToolsFailed(err) => {
                    self.tools = ToolsState::Failed(err);
                    self.queued.clear();
                }
                AppEvent::DownloadTitle { id, title } => {
                    if let Some(d) = self.download_mut(id) {
                        d.label = title;
                    }
                }
                AppEvent::DownloadProgress { id, percent } => {
                    if let Some(d) = self.download_mut(id) {
                        d.percent = percent;
                    }
                }
                AppEvent::DownloadDone { id, path } => {
                    let label = self.finish_download(id);
                    self.refresh_library();
                    self.select_path(&path);
                    self.status = format!("Downloaded: {label}");
                    self.analyze_genre(&path);
                }
                AppEvent::DownloadFailed { id, error } => {
                    let label = self.finish_download(id);
                    self.status = format!("Download failed ({label}): {error}");
                }
                AppEvent::GenreDetected { path, result } => self.genre_detected(path, result),
                AppEvent::Cast(event) => self.cast_event(event),
            }
        }
        self.update_cast();
    }

    pub fn handle_key(&mut self, key: KeyEvent) {
        if key.modifiers.contains(KeyModifiers::CONTROL) && key.code == KeyCode::Char('c') {
            self.should_quit = true;
            return;
        }
        match self.focus {
            Focus::UrlInput => self.handle_input_key(key),
            Focus::Library => self.handle_library_key(key),
            Focus::Filter => self.handle_picker_key(key),
            Focus::ConfirmDelete => self.handle_confirm_key(key),
            Focus::Cast => self.handle_cast_key(key),
        }
    }

    fn handle_input_key(&mut self, key: KeyEvent) {
        match key.code {
            KeyCode::Esc => self.focus = Focus::Library,
            KeyCode::Enter => self.submit_url(),
            KeyCode::Backspace => {
                self.url_input.pop();
            }
            KeyCode::Char(c) => self.url_input.push(c),
            _ => {}
        }
    }

    fn handle_library_key(&mut self, key: KeyEvent) {
        match key.code {
            KeyCode::Char('q') => self.should_quit = true,
            KeyCode::Char('/') | KeyCode::Char('i') => self.focus = Focus::UrlInput,
            KeyCode::Down | KeyCode::Char('j') => self.list_state.select_next(),
            KeyCode::Up | KeyCode::Char('k') => self.list_state.select_previous(),
            KeyCode::Enter => self.play_selected(),
            KeyCode::Char('r') => self.refresh_library(),
            KeyCode::Char(' ') => self.toggle_pause(),
            KeyCode::Char('n') => self.skip(1),
            KeyCode::Char('p') => self.skip(-1),
            KeyCode::Char('s') => self.stop(),
            KeyCode::Right | KeyCode::Char('l') => self.seek_by(5),
            KeyCode::Left | KeyCode::Char('h') => self.seek_by(-5),
            KeyCode::Char('+') | KeyCode::Char('=') => self.change_volume(0.05),
            KeyCode::Char('-') => self.change_volume(-0.05),
            KeyCode::Char('b') => self.cycle_bass(),
            KeyCode::Char('f') => self.open_picker(),
            KeyCode::Char('x') => self.set_filter(None),
            KeyCode::Char('g') => self.analyze_missing_genres(),
            KeyCode::Char('o') => {
                self.repeat = self.repeat.next();
                self.status = format!("Loop: {}", self.repeat.label());
            }
            KeyCode::Char('d') | KeyCode::Delete => self.ask_delete(),
            KeyCode::Char('c') => {
                if self.cast.is_none() {
                    self.cast = Some(Cast::Menu { listen: false });
                }
                self.focus = Focus::Cast;
            }
            KeyCode::Char('v') => {
                self.visual = self.visual.next();
                self.status = format!("Animation: {}", self.visual.label());
            }
            _ => {}
        }
    }

    fn open_picker(&mut self) {
        let field = self.filter.as_ref().map_or(Field::Artist, |f| f.field);
        self.picker = Some(self.picker_for(field));
        self.focus = Focus::Filter;
    }

    fn picker_for(&self, field: Field) -> FilterPicker {
        let values = filter::values(&self.tracks, field);
        // Start on the active value when reopening the picker.
        let selected = self
            .filter
            .as_ref()
            .filter(|f| f.field == field)
            .and_then(|f| {
                values
                    .iter()
                    .position(|(v, _)| v.eq_ignore_ascii_case(&f.value))
            })
            .unwrap_or(0);
        let mut state = ListState::default();
        if !values.is_empty() {
            state.select(Some(selected));
        }
        FilterPicker {
            field,
            values,
            state,
        }
    }

    fn handle_picker_key(&mut self, key: KeyEvent) {
        let Some(picker) = &mut self.picker else {
            self.focus = Focus::Library;
            return;
        };
        match key.code {
            KeyCode::Esc | KeyCode::Char('q') | KeyCode::Char('f') => self.close_picker(),
            KeyCode::Down | KeyCode::Char('j') => picker.state.select_next(),
            KeyCode::Up | KeyCode::Char('k') => picker.state.select_previous(),
            KeyCode::Right | KeyCode::Char('l') | KeyCode::Tab => {
                let field = picker.field.next();
                self.picker = Some(self.picker_for(field));
            }
            KeyCode::Left | KeyCode::Char('h') | KeyCode::BackTab => {
                let field = picker.field.previous();
                self.picker = Some(self.picker_for(field));
            }
            KeyCode::Char('x') => {
                self.set_filter(None);
                self.close_picker();
            }
            KeyCode::Enter => {
                let chosen = picker
                    .state
                    .selected()
                    .and_then(|i| picker.values.get(i))
                    .map(|(value, _)| Filter {
                        field: picker.field,
                        value: value.clone(),
                    });
                if let Some(chosen) = chosen {
                    self.set_filter(Some(chosen));
                }
                self.close_picker();
            }
            _ => {}
        }
    }

    /// Opens the confirmation for deleting the selected track.
    fn ask_delete(&mut self) {
        let Some(track) = self
            .list_state
            .selected()
            .and_then(|i| self.visible.get(i))
            .map(|&i| &self.tracks[i])
        else {
            return;
        };
        self.confirm = Some(ConfirmDelete {
            path: track.path.clone(),
            title: track.title.clone(),
            yes: false,
        });
        self.focus = Focus::ConfirmDelete;
    }

    fn handle_confirm_key(&mut self, key: KeyEvent) {
        let Some(confirm) = &mut self.confirm else {
            self.focus = Focus::Library;
            return;
        };
        let delete = match key.code {
            KeyCode::Left
            | KeyCode::Right
            | KeyCode::Tab
            | KeyCode::BackTab
            | KeyCode::Char('h')
            | KeyCode::Char('l') => {
                confirm.yes = !confirm.yes;
                return;
            }
            KeyCode::Char('y') => true,
            KeyCode::Enter => confirm.yes,
            KeyCode::Char('n') | KeyCode::Esc | KeyCode::Char('q') => false,
            _ => return,
        };
        let confirm = self.confirm.take();
        self.focus = Focus::Library;
        match confirm {
            Some(confirm) if delete => self.delete(&confirm.path, &confirm.title),
            _ => self.status = "Nothing deleted".into(),
        }
    }

    /// Erases a track's file and removes it from the library.
    fn delete(&mut self, path: &Path, title: &str) {
        if self.now_playing.as_deref() == Some(path) {
            self.stop();
        }
        self.unsaved_genres.remove(path);
        match remove_file(path) {
            Ok(()) => {
                self.status = format!("Deleted: {title}");
                let selected = self.list_state.selected();
                self.refresh_library();
                // Stay at the same spot in the list, on the next track.
                let last = self.visible.len().checked_sub(1);
                self.list_state
                    .select(selected.zip(last).map(|(s, last)| s.min(last)));
            }
            Err(err) => self.status = format!("Could not delete {title}: {err}"),
        }
    }

    fn close_picker(&mut self) {
        self.picker = None;
        self.focus = Focus::Library;
    }

    fn set_filter(&mut self, filter: Option<Filter>) {
        self.status = match &filter {
            Some(f) => format!("Showing {}: {} (x to clear)", f.field.label(), f.value),
            None => "Showing all music".into(),
        };
        self.filter = filter;
        self.update_visible();
        self.list_state
            .select((!self.visible.is_empty()).then_some(0));
    }

    fn update_visible(&mut self) {
        self.visible = filter::visible(&self.tracks, self.filter.as_ref());
    }

    fn submit_url(&mut self) {
        let url = self.url_input.trim().to_string();
        if url.is_empty() {
            return;
        }
        if !url.starts_with("http://") && !url.starts_with("https://") {
            self.status = "That doesn't look like a link (it should start with https://)".into();
            return;
        }
        self.url_input.clear();
        self.focus = Focus::Library;

        match &self.tools {
            ToolsState::Ready(_) => self.start_download(url),
            ToolsState::Preparing(_) => {
                self.queued.push(url);
                self.status = "Queued: the download starts once yt-dlp and ffmpeg are ready".into();
            }
            ToolsState::Failed(err) => {
                self.status = format!("Can't download: {err}");
            }
        }
    }

    fn start_download(&mut self, url: String) {
        let ToolsState::Ready(tools) = &self.tools else {
            return;
        };
        let id = self.next_download_id;
        self.next_download_id += 1;
        download::start(id, url.clone(), tools, &self.music_dir, self.tx.clone());
        self.downloads.push(Download {
            id,
            label: url,
            percent: 0.0,
        });
    }

    fn download_mut(&mut self, id: usize) -> Option<&mut Download> {
        self.downloads.iter_mut().find(|d| d.id == id)
    }

    /// Removes a finished download from the list and returns its label.
    fn finish_download(&mut self, id: usize) -> String {
        let index = self.downloads.iter().position(|d| d.id == id);
        index
            .map(|i| self.downloads.remove(i).label)
            .unwrap_or_default()
    }

    fn play_selected(&mut self) {
        if let Some(i) = self.list_state.selected() {
            self.play_index(i);
        }
    }

    /// Plays the track at position `index` of the (filtered) library list.
    fn play_index(&mut self, index: usize) {
        let Some(track) = self.visible.get(index).and_then(|&i| self.tracks.get(i)) else {
            return;
        };
        let Some(player) = &self.player else {
            self.status = "No audio output available".into();
            return;
        };
        let ToolsState::Ready(tools) = &self.tools else {
            self.status = "Still setting up ffmpeg, try again in a moment".into();
            return;
        };
        if let Some(Cast::Listening(listen)) = &self.cast {
            // Playing our own music ends listening to someone else's.
            listen.stop();
            self.cast = None;
        }
        match player.play(&tools.ffmpeg, &track.path, track.duration) {
            Ok(()) => {
                if let Some(Cast::Broadcasting(broadcast)) = &self.cast {
                    broadcast.server.set_track(cast::track_info(track));
                }
                self.palette = cover::cover_art(&track.path)
                    .and_then(|art| cover::palette(&art))
                    .unwrap_or_default();
                self.now_playing = Some(track.path.clone());
                self.status = format!("Playing: {}", track.title);
                self.list_state.select(Some(index));
                self.save_genres();
            }
            Err(err) => self.status = format!("Could not play {}: {err}", track.title),
        }
    }

    /// Position of the playing track in the (filtered) library list.
    fn playing_index(&self) -> Option<usize> {
        let playing = self.now_playing.as_ref()?;
        self.visible
            .iter()
            .position(|&i| &self.tracks[i].path == playing)
    }

    /// Moves `offset` tracks from the current one, wrapping around the list.
    fn skip(&mut self, offset: isize) {
        let len = self.visible.len() as isize;
        if len == 0 {
            return;
        }
        let next = match self.playing_index() {
            Some(i) => (i as isize + offset).rem_euclid(len) as usize,
            None => self.list_state.selected().unwrap_or(0),
        };
        self.play_index(next);
    }

    /// Plays the next track (or the same one, when looping it) when the current one ends.
    fn advance_when_finished(&mut self) {
        let finished = self.player.as_ref().is_some_and(|p| p.is_finished());
        if finished && self.now_playing.is_some() {
            if self.repeat == Repeat::One
                && let Some(i) = self.playing_index()
            {
                self.play_index(i);
                return;
            }
            let last = self.playing_index() == Some(self.visible.len().saturating_sub(1));
            if (last && self.repeat == Repeat::Off) || self.visible.is_empty() {
                self.now_playing = None;
                self.status = "End of list".into();
                self.save_genres();
            } else {
                self.skip(1);
            }
        }
    }

    fn toggle_pause(&mut self) {
        if let Some(player) = &self.player
            && self.now_playing.is_some()
        {
            player.toggle_pause();
        }
    }

    fn stop(&mut self) {
        if let Some(player) = &self.player {
            player.stop();
        }
        self.now_playing = None;
        self.save_genres();
    }

    /// Stops playback and writes any genre still waiting on the playing file.
    pub fn shut_down(&mut self) {
        self.stop();
    }

    fn seek_by(&mut self, seconds: i64) {
        if let Some(player) = &self.player
            && self.now_playing.is_some()
        {
            player.seek_by(seconds);
        }
    }

    fn cycle_bass(&mut self) {
        if let Some(player) = &self.player {
            player.cycle_bass();
            self.status = match player.bass() {
                0 => "Bass boost: off".into(),
                db => format!("Bass boost: +{db} dB"),
            };
        }
    }

    fn change_volume(&mut self, delta: f32) {
        if let Some(player) = &self.player {
            player.change_volume(delta);
            self.status = format!("Volume: {:.0}%", player.volume() * 100.0);
        }
    }

    /// Queues a track for genre detection if its file has no genre yet.
    fn analyze_genre(&mut self, path: &Path) -> bool {
        let Some(jobs) = &self.genre_jobs else {
            return false;
        };
        let Some(track) = self.tracks.iter().find(|t| t.path == path) else {
            return false;
        };
        if track.genre.as_deref().is_some_and(|g| !g.trim().is_empty())
            || self.analyzing.contains(path)
            || self.analyzed.contains(path)
        {
            return false;
        }
        let job = Job {
            path: path.to_path_buf(),
            duration: track.duration,
        };
        if jobs.send(job).is_err() {
            return false;
        }
        self.analyzing.insert(path.to_path_buf());
        true
    }

    /// Queues every track that has no genre.
    fn analyze_missing_genres(&mut self) {
        if self.genre_jobs.is_none() {
            self.status = "Still setting up ffmpeg, try again in a moment".into();
            return;
        }
        let paths: Vec<PathBuf> = self.tracks.iter().map(|t| t.path.clone()).collect();
        let queued = paths.iter().filter(|p| self.analyze_genre(p)).count();
        self.status = if queued == 0 && self.analyzing.is_empty() {
            "Every track already has a genre".into()
        } else {
            format!("Detecting genres: {} left", self.analyzing.len())
        };
    }

    fn genre_detected(&mut self, path: PathBuf, result: Result<Option<String>, String>) {
        self.analyzing.remove(&path);
        self.analyzed.insert(path.clone());
        let Some(index) = self.tracks.iter().position(|t| t.path == path) else {
            return;
        };
        let title = self.tracks[index].title.clone();
        let left = match self.analyzing.len() {
            0 => String::new(),
            n => format!(" ({n} left)"),
        };
        match result {
            Ok(Some(genre)) => {
                self.status = format!("Genre of {title}: {genre}{left}");
                self.tracks[index].genre = Some(genre.clone());
                self.update_visible();
                self.unsaved_genres.insert(path, genre);
                self.save_genres();
            }
            Ok(None) => self.status = format!("No clear genre for {title}{left}"),
            Err(err) => self.status = format!("Could not detect the genre of {title}: {err}"),
        }
    }

    /// Writes detected genres into the files, except the one playing.
    fn save_genres(&mut self) {
        let playing = self.now_playing.clone();
        let ready: Vec<PathBuf> = self
            .unsaved_genres
            .keys()
            .filter(|p| Some(*p) != playing.as_ref())
            .cloned()
            .collect();
        for path in ready {
            if let Some(genre) = self.unsaved_genres.remove(&path)
                && let Err(err) = genre::save_genre(&path, &genre)
            {
                self.status = format!("Could not save the genre of {}: {err}", path.display());
            }
        }
    }

    pub fn refresh_library(&mut self) {
        match library::scan(&self.music_dir) {
            Ok(mut tracks) => {
                // Keep genres detected for a playing file that isn't saved yet.
                for track in &mut tracks {
                    if let Some(genre) = self.unsaved_genres.get(&track.path) {
                        track.genre = Some(genre.clone());
                    }
                }
                self.tracks = tracks;
                self.update_visible();
                if self.list_state.selected().is_none() && !self.visible.is_empty() {
                    self.list_state.select(Some(0));
                }
            }
            Err(err) => self.status = format!("Could not read music folder: {err}"),
        }
    }

    fn select_path(&mut self, path: &Path) {
        if let Some(i) = self
            .visible
            .iter()
            .position(|&i| self.tracks[i].path == path)
        {
            self.list_state.select(Some(i));
        }
    }

    pub fn listening(&self) -> Option<&Listen> {
        match &self.cast {
            Some(Cast::Listening(listen)) => Some(listen),
            _ => None,
        }
    }

    pub fn broadcasting(&self) -> Option<&Broadcast> {
        match &self.cast {
            Some(Cast::Broadcasting(broadcast)) => Some(broadcast),
            _ => None,
        }
    }

    /// Every frame: tells listeners where playback is, refreshes the list
    /// of broadcasters.
    fn update_cast(&mut self) {
        let playing = self.now_playing.is_some();
        let (position, paused) = self.player.as_ref().map_or((0, true), |p| {
            (p.position().as_millis() as u64, p.is_paused())
        });
        match &mut self.cast {
            Some(Cast::Broadcasting(broadcast)) => {
                broadcast.server.set_position(position, playing && !paused);
            }
            Some(Cast::Browsing(browse)) => browse.refresh(),
            _ => {}
        }
    }

    fn close_cast_dialog(&mut self) {
        self.focus = Focus::Library;
        // Only a running broadcast or listening survives the dialog.
        if matches!(self.cast, Some(Cast::Menu { .. } | Cast::Browsing(_))) {
            self.cast = None;
        }
    }

    fn handle_cast_key(&mut self, key: KeyEvent) {
        let Some(state) = &mut self.cast else {
            self.focus = Focus::Library;
            return;
        };
        match state {
            Cast::Menu { listen } => match key.code {
                KeyCode::Left
                | KeyCode::Right
                | KeyCode::Tab
                | KeyCode::BackTab
                | KeyCode::Char('h')
                | KeyCode::Char('l') => *listen = !*listen,
                KeyCode::Char('b') => self.start_broadcast(),
                KeyCode::Char('s') => self.start_browsing(),
                KeyCode::Enter if *listen => self.start_browsing(),
                KeyCode::Enter => self.start_broadcast(),
                KeyCode::Esc | KeyCode::Char('q') | KeyCode::Char('c') => self.close_cast_dialog(),
                _ => {}
            },
            Cast::Broadcasting(broadcast) => match key.code {
                KeyCode::Char('o') => {
                    broadcast.toggle_open();
                    self.status = if broadcast.server.is_open() {
                        "Broadcast open: anyone on the network can listen".into()
                    } else {
                        "Broadcast protected: new listeners need the code".into()
                    };
                }
                KeyCode::Char('f') => {
                    self.status = match broadcast.server.forget_listeners() {
                        Ok(()) => "Paired devices forgotten: they'll need the code again".into(),
                        Err(err) => format!("Could not forget paired devices: {err}"),
                    };
                }
                KeyCode::Char('x') => {
                    broadcast.server.stop();
                    if let Some(player) = &self.player {
                        player.set_cast(None);
                    }
                    self.cast = Some(Cast::Menu { listen: false });
                    self.status = "Broadcast stopped".into();
                }
                KeyCode::Char(' ') => self.toggle_pause(),
                KeyCode::Esc | KeyCode::Char('q') | KeyCode::Char('c') => self.close_cast_dialog(),
                _ => {}
            },
            Cast::Browsing(browse) => match key.code {
                KeyCode::Down | KeyCode::Char('j') => browse.state.select_next(),
                KeyCode::Up | KeyCode::Char('k') => browse.state.select_previous(),
                KeyCode::Enter => {
                    if let Some(found) = browse.selected().cloned() {
                        if !found.compatible {
                            browse.error =
                                Some(format!("{} runs another version of thigh-high", found.name));
                            return;
                        }
                        self.cast = Some(cast::connect(
                            &found,
                            self.tx.clone(),
                            None,
                            thigh_high_cast::LIVE,
                        ));
                    }
                }
                KeyCode::Esc | KeyCode::Char('q') => self.cast = Some(Cast::Menu { listen: true }),
                _ => {}
            },
            Cast::Connecting { closer, .. } => {
                if matches!(key.code, KeyCode::Esc | KeyCode::Char('q')) {
                    if let Some(closer) = closer {
                        closer.close();
                    }
                    self.cast = Some(Cast::Menu { listen: true });
                }
            }
            Cast::AskingCode(ask) => match key.code {
                KeyCode::Char(c) if c.is_ascii_digit() && ask.input.len() < 6 => ask.input.push(c),
                KeyCode::Backspace => {
                    ask.input.pop();
                }
                KeyCode::Enter if ask.can_submit() => {
                    let closer = cast::submit_code(ask, self.tx.clone());
                    let (name, found) = (ask.name.clone(), ask.found.clone());
                    self.cast = Some(Cast::Connecting {
                        name,
                        found,
                        closer,
                        error: None,
                        channel: ask.channel,
                    });
                }
                KeyCode::Esc => self.cast = Some(Cast::Menu { listen: true }),
                _ => {}
            },
            Cast::Listening(listen) => match key.code {
                KeyCode::Char('x') => {
                    listen.stop();
                    if let Some(player) = &self.player {
                        player.stop();
                    }
                    self.palette = Palette::default();
                    self.cast = Some(Cast::Menu { listen: true });
                    self.status = "Stopped listening".into();
                }
                KeyCode::Char(' ') => {
                    if let Some(player) = &self.player {
                        player.toggle_pause();
                    }
                }
                KeyCode::Char('+') | KeyCode::Char('=') => self.change_volume(0.05),
                KeyCode::Char('-') => self.change_volume(-0.05),
                // The list of stations: pick one, Enter tunes to it.
                KeyCode::Down | KeyCode::Char('j') => listen.picker.select_next(),
                KeyCode::Up | KeyCode::Char('k') => listen.picker.select_previous(),
                KeyCode::Enter => {
                    if let Some(channel) = listen.picked() {
                        self.tune(channel);
                    }
                }
                // Straight to the next or previous station.
                KeyCode::Tab | KeyCode::Right | KeyCode::BackTab | KeyCode::Left
                    if !listen.radios.is_empty() =>
                {
                    let step = if matches!(key.code, KeyCode::Tab | KeyCode::Right) {
                        1
                    } else {
                        -1
                    };
                    let channel = listen.channel_after(step);
                    self.tune(channel);
                }
                KeyCode::Esc | KeyCode::Char('q') | KeyCode::Char('c') => self.close_cast_dialog(),
                _ => {}
            },
        }
    }

    /// Hears another channel of the device listened to: live or a radio.
    fn tune(&mut self, channel: u32) {
        let Some(Cast::Listening(listen)) = &self.cast else {
            return;
        };
        if listen.channel == channel {
            return;
        }
        listen.stop();
        let found = listen.found.clone();
        if let Some(player) = &self.player {
            player.stop();
        }
        self.cast = Some(cast::connect(&found, self.tx.clone(), None, channel));
    }

    fn start_broadcast(&mut self) {
        let Some(player) = &self.player else {
            self.status = "No audio output available".into();
            return;
        };
        match Broadcast::start(&cast::device_name(), false) {
            Ok(broadcast) => {
                player.set_cast(Some(broadcast.server.clone()));
                if let Some(track) = self.current_track() {
                    broadcast.server.set_track(cast::track_info(track));
                }
                self.status = format!("Broadcasting as {}", broadcast.name);
                self.cast = Some(Cast::Broadcasting(broadcast));
            }
            Err(err) => self.status = format!("Could not start broadcasting: {err}"),
        }
    }

    fn start_browsing(&mut self) {
        // Our own broadcast (if we just stopped one) isn't listed.
        let own = thigh_high_cast::Identity::load_or_create(&cast::data_dir())
            .ok()
            .map(|identity| identity.short_id());
        self.cast = Some(Cast::Browsing(Browse::start(own)));
    }

    fn cast_event(&mut self, event: CastEvent) {
        use thigh_high_cast::Connected;
        match event {
            CastEvent::Connected(result) => {
                let Some(Cast::Connecting {
                    name,
                    found,
                    error,
                    channel,
                    ..
                }) = self.cast.take()
                else {
                    // Cancelled meanwhile: the connection is simply dropped.
                    return;
                };
                self.cast = Some(match *result {
                    Ok(Connected::Ready(session)) => {
                        return self.start_listening(session, found, channel);
                    }
                    Ok(Connected::NeedsCode(pending)) => {
                        cast::ask_code(name, found, pending, error, channel)
                    }
                    Err(err) => {
                        let mut browse = Browse::start(None);
                        browse.error = Some(connect_error(&name, &err));
                        Cast::Browsing(browse)
                    }
                });
            }
            CastEvent::Paired(result) => {
                let Some(Cast::Connecting {
                    name,
                    found,
                    channel,
                    ..
                }) = self.cast.take()
                else {
                    return;
                };
                match *result {
                    Ok(session) => self.start_listening(session, found, channel),
                    Err(
                        err @ (thigh_high_cast::client::Error::WrongCode
                        | thigh_high_cast::client::Error::CodeChanged),
                    ) => {
                        // The connection is spent: reconnect to ask again.
                        let message = match err {
                            thigh_high_cast::client::Error::CodeChanged => {
                                "Too many wrong codes: type the new code shown"
                            }
                            _ => "Wrong code, try again",
                        };
                        self.cast = Some(cast::connect(
                            &found,
                            self.tx.clone(),
                            Some(message.into()),
                            channel,
                        ));
                    }
                    Err(err) => {
                        let mut browse = Browse::start(None);
                        browse.error = Some(connect_error(&name, &err));
                        self.cast = Some(Cast::Browsing(browse));
                    }
                }
            }
            CastEvent::Track(session, track) => {
                if let Some(Cast::Listening(listen)) = &mut self.cast
                    && listen.session == session
                {
                    self.palette = track
                        .cover
                        .as_deref()
                        .and_then(cover::palette)
                        .unwrap_or_default();
                    listen.lyrics = track
                        .lyrics
                        .as_deref()
                        .and_then(thigh_high_cast::lyrics::Lyrics::parse);
                    self.status = format!("{} is playing: {}", listen.name, track.title);
                    listen.track = Some(track);
                }
            }
            CastEvent::State(session, playing) => {
                if let Some(Cast::Listening(listen)) = &mut self.cast
                    && listen.session == session
                {
                    listen.playing = playing;
                }
            }
            CastEvent::Channels(session, current, live, radios) => {
                if let Some(Cast::Listening(listen)) = &mut self.cast
                    && listen.session == session
                {
                    listen.set_channels(current, live, radios);
                }
            }
            CastEvent::Ended(session, reason) => {
                if let Some(Cast::Listening(listen)) = &self.cast
                    && listen.session == session
                {
                    self.status = match reason {
                        None => format!("{} stopped broadcasting", listen.name),
                        Some(err) => format!("Lost {}: {err}", listen.name),
                    };
                    if let Some(player) = &self.player {
                        player.stop();
                    }
                    self.palette = Palette::default();
                    self.cast = None;
                    if self.focus == Focus::Cast {
                        self.focus = Focus::Library;
                    }
                }
            }
        }
    }

    fn start_listening(
        &mut self,
        session: thigh_high_cast::Session,
        found: thigh_high_cast::discovery::Found,
        channel: u32,
    ) {
        if self.player.is_none() {
            self.status = "No audio output available".into();
            self.cast = None;
            return;
        }
        // Our own music stops; the broadcast takes over the speakers.
        self.stop();
        let Some(player) = &self.player else { return };
        match cast::listen(
            session,
            found,
            channel,
            player.sample_rate(),
            player.tap().clone(),
            self.tx.clone(),
        ) {
            Ok((listen, source)) => {
                player.play_source(source);
                self.status = format!("Listening to {}", listen.name);
                self.cast = Some(Cast::Listening(listen));
            }
            Err(err) => {
                self.status = format!("Could not listen: {err}");
                self.cast = None;
            }
        }
    }

    pub fn current_track(&self) -> Option<&Track> {
        let playing = self.now_playing.as_ref()?;
        self.tracks.iter().find(|t| &t.path == playing)
    }
}

/// Deletes a file, retrying briefly: on Windows a file can't be deleted while
/// the ffmpeg process that was playing it is still shutting down.
fn remove_file(path: &Path) -> std::io::Result<()> {
    let mut attempts = 0;
    loop {
        match std::fs::remove_file(path) {
            Err(err) if attempts < 10 && err.kind() != std::io::ErrorKind::NotFound => {
                attempts += 1;
                thread::sleep(std::time::Duration::from_millis(100));
            }
            result => return result,
        }
    }
}

/// Why a connection failed, with a hint when the device can't be reached.
fn connect_error(name: &str, err: &thigh_high_cast::client::Error) -> String {
    match err {
        thigh_high_cast::client::Error::Io(_) => format!(
            "{name}: can't reach it ({err}). On a public or school Wi-Fi, devices are often isolated from each other: try a phone hotspot"
        ),
        _ => format!("{name}: {err}"),
    }
}
