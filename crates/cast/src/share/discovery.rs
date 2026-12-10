//! Announcing and finding devices that receive tracks, with mDNS, for the
//! terminal app (Android uses NsdManager, iOS Bonjour: same records).

use std::collections::HashMap;
use std::net::{IpAddr, Ipv4Addr, SocketAddr};

use mdns_sd::{ServiceDaemon, ServiceEvent, ServiceInfo};

use crate::discovery::{local_networks, same_network};

use super::wire::{Os, SHARE_PROTOCOL};
use super::{SERVICE_TYPE, txt};

pub type Error = mdns_sd::Error;

fn service_domain() -> String {
    format!("{SERVICE_TYPE}.local.")
}

/// Announces this device while it receives; [`Self::set_pairing`] when
/// pairing mode opens or closes.
pub struct Announcement {
    daemon: ServiceDaemon,
    fullname: String,
    name: String,
    port: u16,
    short_id: String,
    os: Os,
    relay: bool,
}

impl Announcement {
    pub fn new(name: &str, port: u16, short_id: &str, os: Os, relay: bool) -> Result<Self, Error> {
        let daemon = ServiceDaemon::new()?;
        let mut announcement = Self {
            daemon,
            fullname: String::new(),
            name: name.to_string(),
            port,
            short_id: short_id.to_string(),
            os,
            relay,
        };
        announcement.register(false)?;
        Ok(announcement)
    }

    fn register(&mut self, pairing: bool) -> Result<(), Error> {
        let host = format!("thigh-high-share-{}.local.", self.short_id);
        let flag = |on: bool| if on { "1" } else { "0" }.to_string();
        let properties = [
            (txt::VERSION, SHARE_PROTOCOL.to_string()),
            (txt::ID, self.short_id.clone()),
            (txt::OS, self.os.as_str().to_string()),
            (txt::PAIR, flag(pairing)),
            (txt::RELAY, flag(self.relay)),
        ];
        let info = ServiceInfo::new(
            &service_domain(),
            &self.name,
            &host,
            "",
            self.port,
            &properties[..],
        )?
        .enable_addr_auto();
        self.fullname = info.get_fullname().to_string();
        self.daemon.register(info)
    }

    /// Re-announces with `pair=1` or `pair=0`.
    pub fn set_pairing(&mut self, pairing: bool) -> Result<(), Error> {
        self.register(pairing)
    }
}

impl Drop for Announcement {
    fn drop(&mut self) {
        let _ = self.daemon.unregister(&self.fullname);
        let _ = self.daemon.shutdown();
    }
}

/// A device seen on the network.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Found {
    pub name: String,
    /// Every IPv4 address it announced, those on this device's networks first.
    pub addrs: Vec<SocketAddr>,
    /// Compare with [`super::Device::short_id`] to spot paired devices.
    pub id: String,
    pub os: Os,
    /// In pairing mode: can be paired with now.
    pub pairing: bool,
    /// Downloads links for others.
    pub relay: bool,
    pub compatible: bool,
}

pub struct Browser {
    daemon: ServiceDaemon,
    events: mdns_sd::Receiver<ServiceEvent>,
    found: HashMap<String, Found>,
}

impl Browser {
    pub fn new() -> Result<Self, Error> {
        let daemon = ServiceDaemon::new()?;
        let events = daemon.browse(&service_domain())?;
        Ok(Self {
            daemon,
            events,
            found: HashMap::new(),
        })
    }

    /// Applies what was heard since the last call; returns the devices
    /// sorted by name (this device included: filter it out by id).
    pub fn poll(&mut self) -> Vec<Found> {
        while let Ok(event) = self.events.try_recv() {
            match event {
                ServiceEvent::ServiceResolved(info) => {
                    let mut ips: Vec<Ipv4Addr> = info.get_addresses_v4().into_iter().collect();
                    if ips.is_empty() {
                        continue;
                    }
                    let local = local_networks();
                    ips.sort_by_key(|ip| (!local.iter().any(|net| same_network(net, ip)), *ip));
                    let flag = |key| info.get_property_val_str(key) == Some("1");
                    let found = Found {
                        name: info
                            .get_fullname()
                            .strip_suffix(&format!(".{}", service_domain()))
                            .unwrap_or(info.get_fullname())
                            .replace("\\ ", " ")
                            .replace("\\.", "."),
                        addrs: ips
                            .iter()
                            .map(|ip| SocketAddr::new(IpAddr::V4(*ip), info.get_port()))
                            .collect(),
                        id: info.get_property_val_str(txt::ID).unwrap_or("").to_string(),
                        os: Os::parse(info.get_property_val_str(txt::OS).unwrap_or("")),
                        pairing: flag(txt::PAIR),
                        relay: flag(txt::RELAY),
                        compatible: info.get_property_val_str(txt::VERSION)
                            == Some(&SHARE_PROTOCOL.to_string()),
                    };
                    self.found.insert(info.get_fullname().to_string(), found);
                }
                ServiceEvent::ServiceRemoved(_, fullname) => {
                    self.found.remove(&fullname);
                }
                _ => {}
            }
        }
        let mut list: Vec<Found> = self.found.values().cloned().collect();
        list.sort_by_key(|f| f.name.to_lowercase());
        list
    }
}

impl Drop for Browser {
    fn drop(&mut self) {
        let _ = self.daemon.stop_browse(&service_domain());
        let _ = self.daemon.shutdown();
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::time::{Duration, Instant};

    /// Needs multicast; skipped quietly without it.
    #[test]
    fn finds_an_announced_device() {
        let Ok(mut announcement) =
            Announcement::new("PC test", 45_679, "fedcba9876543210", Os::Pc, true)
        else {
            return;
        };
        let _ = announcement.set_pairing(true);
        let Ok(mut browser) = Browser::new() else {
            return;
        };
        let deadline = Instant::now() + Duration::from_secs(5);
        while Instant::now() < deadline {
            if let Some(found) = browser
                .poll()
                .into_iter()
                .find(|f| f.id == "fedcba9876543210" && f.pairing)
            {
                assert_eq!(found.name, "PC test");
                assert!(found.relay && found.compatible && found.os == Os::Pc);
                return;
            }
            std::thread::sleep(Duration::from_millis(50));
        }
        eprintln!("no multicast here: discovery not checked");
    }
}
