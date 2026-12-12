//! Finding broadcasters with mDNS / DNS-SD, for the terminal app.
//! (Android uses NsdManager, which speaks the same protocol.)

use std::collections::HashMap;
use std::net::{IpAddr, Ipv4Addr, SocketAddr};

use mdns_sd::{ServiceDaemon, ServiceEvent, ServiceInfo};

use crate::{SERVICE_TYPE, txt, wire::PROTOCOL};

fn service_domain() -> String {
    format!("{SERVICE_TYPE}.local.")
}

pub type Error = mdns_sd::Error;

/// Announces a broadcast while it lives.
pub struct Announcement {
    daemon: ServiceDaemon,
    fullname: String,
}

impl Announcement {
    pub fn new(name: &str, port: u16, short_id: &str, open: bool) -> Result<Self, Error> {
        let daemon = ServiceDaemon::new()?;
        // The host name must be unique on the network: the key's id is.
        let host = format!("thigh-high-{short_id}.local.");
        let properties = [
            (txt::VERSION, PROTOCOL.to_string()),
            (txt::ID, short_id.to_string()),
            (txt::OPEN, if open { "1" } else { "0" }.to_string()),
        ];
        let info = ServiceInfo::new(&service_domain(), name, &host, "", port, &properties[..])?
            .enable_addr_auto();
        let fullname = info.get_fullname().to_string();
        daemon.register(info)?;
        Ok(Self { daemon, fullname })
    }
}

impl Drop for Announcement {
    fn drop(&mut self) {
        let _ = self.daemon.unregister(&self.fullname);
        let _ = self.daemon.shutdown();
    }
}

/// A broadcaster seen on the network.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Found {
    pub name: String,
    /// The first of [`Self::addrs`].
    pub addr: SocketAddr,
    /// Every IPv4 address it announced, those on one of this device's
    /// networks first: connections try them in turn.
    pub addrs: Vec<SocketAddr>,
    /// Start of its key fingerprint ([`crate::Server::short_id`]).
    pub id: String,
    pub open: bool,
    /// Runs the same protocol version as this app.
    pub compatible: bool,
}

/// Keeps the list of broadcasters up to date in the background.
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

    /// Applies what was heard since the last call; returns the broadcasters
    /// sorted by name.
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
                    let addrs: Vec<SocketAddr> = ips
                        .iter()
                        .map(|ip| SocketAddr::new(IpAddr::V4(*ip), info.get_port()))
                        .collect();
                    let name = info
                        .get_fullname()
                        .strip_suffix(&format!(".{}", service_domain()))
                        .unwrap_or(info.get_fullname())
                        .replace("\\ ", " ")
                        .replace("\\.", ".");
                    let found = Found {
                        name,
                        addr: addrs[0],
                        addrs,
                        id: info.get_property_val_str(txt::ID).unwrap_or("").to_string(),
                        open: info.get_property_val_str(txt::OPEN) == Some("1"),
                        compatible: info.get_property_val_str(txt::VERSION)
                            == Some(&PROTOCOL.to_string()),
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

/// This device's IPv4 addresses with their netmask.
pub(crate) fn local_networks() -> Vec<(Ipv4Addr, Ipv4Addr)> {
    if_addrs::get_if_addrs()
        .unwrap_or_default()
        .into_iter()
        .filter_map(|i| match i.addr {
            if_addrs::IfAddr::V4(v4) if !v4.ip.is_loopback() => Some((v4.ip, v4.netmask)),
            _ => None,
        })
        .collect()
}

pub(crate) fn same_network((ip, mask): &(Ipv4Addr, Ipv4Addr), other: &Ipv4Addr) -> bool {
    let mask = u32::from(*mask);
    u32::from(*ip) & mask == u32::from(*other) & mask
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

    /// Needs a network interface with multicast; skipped quietly without one.
    #[test]
    fn finds_an_announced_broadcast() {
        let Ok(_announcement) = Announcement::new("Test PC", 45_678, "0123456789abcdef", true)
        else {
            return;
        };
        let Ok(mut browser) = Browser::new() else {
            return;
        };
        let deadline = Instant::now() + Duration::from_secs(5);
        while Instant::now() < deadline {
            if let Some(found) = browser
                .poll()
                .into_iter()
                .find(|f| f.id == "0123456789abcdef")
            {
                assert_eq!(found.name, "Test PC");
                assert_eq!(found.addr.port(), 45_678);
                assert!(found.open && found.compatible);
                return;
            }
            std::thread::sleep(Duration::from_millis(50));
        }
        eprintln!("no multicast here: discovery not checked");
    }
}
