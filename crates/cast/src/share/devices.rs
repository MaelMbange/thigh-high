//! The devices this one paired with for sharing, kept in
//! `share-devices.txt` next to the device's key. Separate from the
//! broadcast's listeners: being allowed to listen isn't being allowed to
//! send files.

use std::io;
use std::path::Path;

use crate::identity::{Lines, hex};

use super::wire::Os;

const AUTO_ACCEPT: u8 = 1;

/// A paired device.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Device {
    /// Its key fingerprint in hex (64 digits). The first 16 are announced
    /// on the network as `id`.
    pub id: String,
    pub name: String,
    pub os: Os,
    /// Its transfers and relay requests need no prompt.
    pub auto_accept: bool,
}

impl Device {
    /// The `id` it announces on the network.
    pub fn short_id(&self) -> &str {
        &self.id[..16.min(self.id.len())]
    }
}

pub(crate) struct Devices(Lines);

/// Flags byte, then the os byte.
fn flags(auto_accept: bool, os: Os) -> Vec<u8> {
    vec![
        if auto_accept { AUTO_ACCEPT } else { 0 },
        match os {
            Os::Android => 1,
            Os::Ios => 2,
            Os::Pc => 3,
        },
    ]
}

fn device(fp: &[u8], flags: &[u8], name: String) -> Device {
    Device {
        id: hex(fp),
        name,
        auto_accept: flags.first().is_some_and(|f| f & AUTO_ACCEPT != 0),
        os: match flags.get(1) {
            Some(1) => Os::Android,
            Some(2) => Os::Ios,
            _ => Os::Pc,
        },
    }
}

impl Devices {
    pub(crate) fn new(dir: &Path) -> Self {
        Self(Lines {
            path: dir.join("share-devices.txt"),
        })
    }

    pub(crate) fn get(&self, fingerprint: &[u8; 32]) -> Option<Device> {
        self.0
            .read()
            .into_iter()
            .find(|(fp, _, _)| fp[..] == fingerprint[..])
            .map(|(fp, f, name)| device(&fp, &f, name))
    }

    /// Adds a device after a pairing, or updates its name and os; keeps
    /// its auto-accept choice.
    pub(crate) fn remember(
        &self,
        fingerprint: &[u8; 32],
        name: &str,
        os: Os,
    ) -> io::Result<Device> {
        let mut entries = self.0.read();
        let auto = entries
            .iter()
            .find(|(fp, _, _)| fp[..] == fingerprint[..])
            .is_some_and(|(_, f, _)| f.first().is_some_and(|f| f & AUTO_ACCEPT != 0));
        entries.retain(|(fp, _, _)| fp[..] != fingerprint[..]);
        let name: String = name.chars().filter(|c| !c.is_control()).take(64).collect();
        entries.push((fingerprint.to_vec(), flags(auto, os), name.clone()));
        self.0.write(&entries)?;
        Ok(device(fingerprint, &flags(auto, os), name))
    }

    /// Paired devices, oldest first.
    pub(crate) fn list(&self) -> Vec<Device> {
        self.0
            .read()
            .into_iter()
            .map(|(fp, f, name)| device(&fp, &f, name))
            .collect()
    }

    /// `id` as in [`Device::id`]. False if no such device.
    pub(crate) fn set_auto_accept(&self, id: &str, on: bool) -> io::Result<bool> {
        let mut entries = self.0.read();
        let mut found = false;
        for (fp, f, _) in entries.iter_mut() {
            if hex(fp) == id {
                let os = device(fp, f, String::new()).os;
                *f = flags(on, os);
                found = true;
            }
        }
        if found {
            self.0.write(&entries)?;
        }
        Ok(found)
    }

    /// The device will have to pair again, both ways.
    pub(crate) fn forget(&self, id: &str) -> io::Result<()> {
        let entries: Vec<_> = self
            .0
            .read()
            .into_iter()
            .filter(|(fp, _, _)| hex(fp) != id)
            .collect();
        self.0.write(&entries)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn keeps_devices() {
        let dir = std::env::temp_dir().join(format!("th-share-devices-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        let devices = Devices::new(&dir);
        assert!(devices.get(&[1; 32]).is_none());
        let d = devices.remember(&[1; 32], "PC\nde Mael", Os::Pc).unwrap();
        assert_eq!(d.name, "PCde Mael");
        assert!(!d.auto_accept);
        assert!(devices.set_auto_accept(&d.id, true).unwrap());
        // A new pairing keeps the choice.
        let d = devices.remember(&[1; 32], "PC", Os::Pc).unwrap();
        assert!(d.auto_accept);
        devices.remember(&[2; 32], "Pixel", Os::Android).unwrap();
        let list = devices.list();
        assert_eq!(list.len(), 2);
        assert_eq!(list[1].os, Os::Android);
        assert_eq!(list[0].short_id().len(), 16);
        devices.forget(&d.id).unwrap();
        assert!(devices.get(&[1; 32]).is_none());
        let _ = std::fs::remove_dir_all(dir);
    }
}
