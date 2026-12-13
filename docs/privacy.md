# Privacy policy: SerpentSoftware TV Remote

Last updated: 13 December 2026

SerpentSoftware TV Remote (`de.serpentsoftware.tvremote`) is a remote control for Android TV and
Google TV devices on your home network.

**What the app collects:** nothing. It has no accounts, no analytics, no advertising, no crash
reporting and no servers of its own. No data leaves your home network.

**What the app stores on your phone:** the TVs you add (name, network address, MAC address for
Wake-on-LAN), the certificate each TV showed when you paired it, and the app's own pairing key. These
stay in the app's private storage, are not backed up to the cloud and are deleted when you uninstall
the app.

**Network use:** the app finds TVs on your local network (mDNS), talks to them directly with the
Android TV Remote protocol (TLS, ports 6466 and 6467), asks the optional Vetro launcher on the TV for
its app list (port 6470), and sends Wake-on-LAN packets to wake a TV. It contacts nothing on the
internet.

**Permissions:** `INTERNET` and `ACCESS_NETWORK_STATE`, used only for the local connections above.

**Children:** the app collects no data from anyone, children included.

**Changes:** changes to this policy are made in this file; its history is public in this repository.

**Contact:** open an issue at https://github.com/Vondor/SerpentSoftware-TVRemote/issues.
