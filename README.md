# Origo

Real player IPs behind [Zeraph](https://zeraph.app), without PROXY protocol and without a list of edge IPs to maintain.

Supports Minecraft **1.21.11 – 26.4** (Java 21+).

## Setup

Drop `Origo.jar` into `plugins/` (or `mods/` on Fabric/NeoForge) and restart. That's it.

Keep **Proxy protocol** off for the backend in the Zeraph panel, and your server's own PROXY protocol setting off too.

## How it works

For backends without proxy protocol, the Zeraph edge appends the player's address to the hostname in the Minecraft handshake. Origo reads it, sets it as the connection's address and removes it, so your server and plugins see the real IP and the hostname the player typed.

Origo downloads Zeraph's edge addresses from zeraph.app, checks for changes every 15 minutes, and only trusts the appended address on connections from an edge. The last list is kept in `edges.txt` next to `config.yml`, for when zeraph.app can't be reached at startup.

Bedrock players who join through Geyser on the same server are left alone: Origo doesn't check them or change their address.

## Config

`config.yml` in the plugin's folder (`config/origo/` on Fabric/NeoForge):

```yaml
# Refuse connections that don't come through a Zeraph edge.
edge-only: false

# Only let players in who join with one of these hostnames, for example [play.example.com, example.com].
# Leave it empty to accept any hostname.
allowed-hosts: []
```

`edge-only` checks where a connection comes from, not which domain it was made for. To accept only your own domains, list them in `allowed-hosts` and turn on `edge-only` too, because someone who connects directly can claim any hostname. If a domain sends players on to another hostname with an SRV record, list both. Server-list pings are checked as well, so a hostname that isn't listed shows the server as offline.

A `config.yml` made by an older version doesn't have `allowed-hosts` yet; add the line yourself if you want to use it. Restart the server after changing the file.

## Build

```sh
./gradlew clean build   # build/libs/Origo-<version>.jar
```

## License

[MIT](LICENSE)
