# Running FamLogic behind a reverse proxy

A reverse proxy (Nginx Proxy Manager, NPMplus, nginx, Caddy, Traefik, Cloudflare) sits between the phone and FamLogic. FamLogic works behind any of them, but a few of their default settings break the Android app while the website still looks fine. This page lists what the app needs and how to fix each proxy. For choosing a way in from outside the house, see [RemoteAccess.md](RemoteAccess.md).

## What the app needs from any proxy

1. **Plain requests reach FamLogic untouched.** The app makes ordinary calls such as `GET /v1/setup` (is this a FamLogic server?), `POST /v1/session` (sign in) and `GET /v1/groups`. Anything that answers these with a login page, a challenge page, a redirect or a 403 stops the app. The app announces itself as `okhttp`, not as a browser.
2. **Live updates are a stream.** `GET /v1/events` stays open and sends a line at once (`: connected`), then a hint whenever something changes and a keep-alive line every 15 seconds. The proxy must not hold it back (no buffering) and must not close it for being quiet for less than a minute.
3. **Uploads up to 25 MiB.** FamLogic refuses larger files itself, with "that file is too large". A proxy limit lower than 25 MiB answers first with its own page.
4. **Nothing in the way of the app's sign-in.** The app signs in with its own token on every call (`Authorization: Bearer ...`). Do not put a second login (a single-sign-on page, basic auth, an access gate) in front of `/v1/`.

## Forwarded addresses

FamLogic does not read `X-Forwarded-For`, `X-Forwarded-Proto` or `Forwarded`, and it does not trust any proxy to say who the caller is. Nothing in FamLogic depends on those headers, so you cannot break it by leaving them out. The examples below set them anyway so your proxy's own logs are right.

## nginx and Nginx Proxy Manager

(NPMplus has its own section below.) Nginx Proxy Manager writes nginx files for you. Use the same settings: in the proxy host, turn on **Websockets Support** (harmless here) and put the lines below in the **Advanced** tab. The working file is [deploy/proxy/nginx.conf](../deploy/proxy/nginx.conf).

```
client_max_body_size 30m;     # nginx allows only 1 MiB by default
proxy_buffering off;          # lets the live stream through at once
proxy_read_timeout 1h;
proxy_http_version 1.1;
```

In Nginx Proxy Manager, also **turn off "Block Common Exploits"** for this host if the app is refused. That option refuses requests that look like attacks and can refuse a phone app's calls. If you also use an Access List, leave it off this host or allow `/v1/`.

## NPMplus

NPMplus ([ZoeyVid/NPMplus](https://github.com/ZoeyVid/NPMplus)) is a different project from Nginx Proxy Manager: it has its own switches and drops some of the old ones. What follows is from its README and its configuration templates, read on 30 December 2026. It has not been run against FamLogic in our checks, so if something below does not match what you see, tell us.

**What is fine as it comes**

- **Live updates.** FamLogic's stream sends the header `X-Accel-Buffering: no`, and NPMplus's "Response Buffering" honours it in its default "On (auto)" choice. If live updates arrive late, set Response Buffering to **Off (auto)** on the FamLogic host, which the NPMplus README recommends for server-sent events.
- **Websockets** are always on in NPMplus (the switch was removed), so there is nothing to turn on. FamLogic does not use them anyway.
- **Upload size.** nginx's global limit in NPMplus is off (`client_max_body_size 0`) for proxy hosts. The 1 MiB limit in its configuration belongs to NPMplus's own admin page, not to your hosts.
- **Forwarded addresses.** NPMplus sets the usual forwarding headers. FamLogic ignores them (see above).

**What can refuse the app**

- **"Send noindex header and block some user agents"** on the host. It answers with status 444 (the connection is closed with no reply, so the app reports a network error, not a 403) to crawlers it lists: search engine and AI crawler names such as Googlebot, GPTBot and ClaudeBot. It does not list `okhttp`, so it should not stop the app, but it is the first thing to switch off while testing.
- **CrowdSec AppSec.** If you set up CrowdSec with AppSec, it blocks requests with a body over **10 MiB** by default, which would refuse larger FamLogic uploads (FamLogic allows 25 MiB). Turn on **Disable CrowdSec AppSec** for the FamLogic host, or for the path `/v1/` in a custom location. AppSec also buffers upload bodies whatever other setting you choose. Other CrowdSec rules, and any CrowdSec ban list, can also refuse a phone's address; check CrowdSec's decisions for the phone's mobile address.
- **Access lists, country blocks and "Auth Request"** (Anubis, Authelia, oauth2-proxy, Tinyauth). A login or challenge page in front of `/v1/` stops the app, because the app cannot answer it. Anubis in particular answers with 401 or 403 and a challenge. Leave these off the FamLogic host, or bypass `/v1/`.
- **Cloudflare in front of NPMplus.** If you also use Cloudflare's proxy, its bot protection and WAF rules apply first; see the Cloudflare section below.

**A short checklist for NPMplus:** on the FamLogic proxy host, turn off the user-agent blocking, turn on "Disable CrowdSec AppSec", remove any access list or auth request, leave Response Buffering on "On (auto)" (or "Off (auto)"), and then run the two curl checks at the end of this page.

## Caddy

[deploy/proxy/Caddyfile](../deploy/proxy/Caddyfile). Caddy streams and has no upload limit by default; `flush_interval -1` sends live updates on at once.

```
famlogic.example.test {
	reverse_proxy 127.0.0.1:8090 {
		flush_interval -1
	}
}
```

## Traefik

[deploy/proxy/traefik-dynamic.yml](../deploy/proxy/traefik-dynamic.yml). Traefik streams and has no upload limit unless you add the `buffering` middleware: do not add it to FamLogic's router. Do not put a forward-auth or basic-auth middleware on it either. Set `responseForwarding.flushInterval` as in the file.

## Cloudflare (proxy or tunnel)

Cloudflare sits in front as a company-run proxy. Its protections are the common reason a phone app is refused while a browser works.

- **Bot protection.** "Bot Fight Mode", "Super Bot Fight Mode" and the browser integrity check challenge or block clients that are not browsers, and the app is not one. Add a rule that skips them for your FamLogic host (or for the path `/v1/`).
- **Managed WAF rules** can answer 403 to calls that look like attacks. Check **Security > Events** for the blocked request, and add a skip rule for it.
- **Cloudflare Access** (a login page in front of the site) cannot be used for `/v1/`: the app cannot sign in to it. Bypass `/v1/` or do not use it.
- **Streaming.** Cloudflare passes server-sent events when the server flushes, which FamLogic does. FamLogic sends a line every 15 seconds, so the stream is never silent for long.
- **Upload size.** The free plan allows 100 MB, more than FamLogic's 25 MiB.
- **A tunnel** (cloudflared) needs no open port, and the same protections apply.

Cloudflare also sees all your traffic. That is the price of the free protection; see [RemoteAccess.md](RemoteAccess.md) for the alternatives.

## Running at home only (a LAN-only access list, a VPN, local DNS)

Many households keep FamLogic reachable only from the home network on purpose, usually with a proxy access list that allows only home addresses (for example 192.168.0.0/16, 10.0.0.0/8, 172.16.0.0/12), or a country or address block for everything else. That is a good setup, and it works with the Android app, with two things to know.

**A phone on mobile data is outside the house.** The proxy sees the phone's mobile address, not a home address, and the access list refuses it. What the app says depends on how the proxy refuses:

- **A bare 403 or 401** (an access list or a login wall, with no FamLogic answer in it). Newer versions of the app, from the release after 30 December 2026, say on opening: "The server's address refused this phone. Some homes only allow the server on home Wi-Fi or over a VPN." Your sign-in is kept and nothing is lost; it works again once the phone is on that network. Older versions show a general "cannot reach the server" line.
- **A closed connection with no answer** (for example NPMplus's 444, or a firewall drop) or **an error or web page** from the proxy. The app cannot tell these from a server that is down, so it says it cannot reach the server.

The fix is not to loosen the list but to make the phone look like it is at home, in one of two ways:

1. **Reach the proxy through a VPN.** Put the phone on a private network that reaches home: Tailscale, WireGuard, or your router's VPN. Over the VPN the proxy sees a home or VPN address, which the list allows. Allow the VPN's range in the access list if the proxy sees it as a different address (Tailscale uses 100.64.0.0/10). Turn on the VPN, or "always on" for it, on each family phone. [RemoteAccess.md](RemoteAccess.md) covers Tailscale.
2. **Use the same name inside and outside.** Give the proxy a name such as `famlogic.example.test` with a real certificate, and use that one name in the app. Outside the house the name does not reach anything (or, with a VPN, reaches it); inside, local DNS (the router, Pi-hole, AdGuard Home or your DNS server) answers with the proxy's home address. The phone is then at home whenever it is on the house Wi-Fi and uses the same address everywhere else.

**Local DNS must point at the proxy, not at FamLogic.** If local DNS answers with FamLogic's own address and port (for example `192.168.1.20:8090`), the phone skips the proxy and its certificate, and the app's release builds refuse plain `http`. Point the name at the proxy's address (usually port 443), and keep FamLogic itself closed to the network as [RemoteAccess.md](RemoteAccess.md) says.

**Other things to check at home:**

- **Split DNS and a public name.** If the name also exists in public DNS, the phone may use the public answer (some phones and routers bypass local DNS, for example with "Private DNS" or "DNS over HTTPS"). Then the phone arrives from outside and is refused. Turn off private DNS for the home network, or use the VPN.
- **Proxy in front of a proxy.** If Cloudflare or another proxy sits in front of the one with the list, the list sees that proxy's address, not the phone's, and may refuse everyone or allow everyone. Check the log for the address the list actually saw.
- **IPv6.** A phone on home Wi-Fi may reach the proxy by an IPv6 address that the list does not allow. Allow your home IPv6 prefix, or look in the proxy's log for the refused address.
- **Checking it.** From the phone's browser on the home Wi-Fi, open `https://your-name/v1/setup`. You should see FamLogic's short JSON answer (`needsSetup`, `setupEnabled`). Then turn Wi-Fi off and try again over the VPN. If the first works and the second does not, the VPN's address is not in the list.

## Other things that refuse a phone app

Any of these in front of FamLogic can answer the app with a 403 or a web page: an intrusion filter or fail2ban rule keyed on request patterns, ModSecurity or another web application firewall, a login in front of the whole site (Authelia, Authentik, Keycloak or a forward-auth gate), and a country or address allow-list that does not include your phone's mobile network.

## Checking it from a computer

Replace the address with yours. Each of these should give the answer shown.

```
curl -s -H 'User-Agent: okhttp/4.12.0' https://famlogic.example.test/v1/setup
# {"demo":false,"needsSetup":false,"setupEnabled":true}   (FamLogic's own answer, not a web page)

curl -sN --max-time 20 -H 'Authorization: Bearer <a token>' https://famlogic.example.test/v1/events
# starts with ": connected" at once and shows ": keep-alive" after about 15 seconds
```

If the first call gives HTML, a 403, a redirect or a challenge page, a protection described above is answering instead of FamLogic. If the second prints nothing until it ends, the proxy is buffering.

## How this is tested

[tools/ops/proxy-drill.sh](../tools/ops/proxy-drill.sh) runs FamLogic behind nginx, Caddy and Traefik with the settings in [deploy/proxy/](../deploy/proxy/) and makes the app's calls through each: the setup check, sign-in, the live stream (it must start at once and still be open after 20 seconds) and uploads (5 MiB passes; 26 MiB is refused by FamLogic itself). It also runs nginx with its defaults to show that the same upload is refused there. It runs in CI. Cloudflare and Nginx Proxy Manager's own switches cannot be run in CI, so their advice above is from their documented behaviour; if one of them still refuses the app, tell us which setting it was.
