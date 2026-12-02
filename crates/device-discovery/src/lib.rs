use anyhow::Result;
use mdns_sd::{ServiceDaemon, ServiceInfo};
use std::collections::HashMap;

pub const SERVICE_TYPE: &str = "_pcmedia._tcp.local.";

pub struct MdnsRegistration {
    daemon: ServiceDaemon,
    fullname: String,
}

impl MdnsRegistration {
    pub fn register(
        server_id: &str,
        name: &str,
        host_name: &str,
        ip: &str,
        port: u16,
    ) -> Result<Self> {
        let daemon = ServiceDaemon::new()?;
        let properties = HashMap::from([
            ("serverId".to_string(), server_id.to_string()),
            ("name".to_string(), name.to_string()),
            ("port".to_string(), port.to_string()),
            ("apiVersion".to_string(), "1".to_string()),
        ]);
        let service = ServiceInfo::new(SERVICE_TYPE, name, host_name, ip, port, Some(properties))?
            .enable_addr_auto();
        let fullname = service.get_fullname().to_string();
        daemon.register(service)?;
        Ok(Self { daemon, fullname })
    }
}

impl Drop for MdnsRegistration {
    fn drop(&mut self) {
        let _ = self.daemon.unregister(&self.fullname);
        let _ = self.daemon.shutdown();
    }
}
