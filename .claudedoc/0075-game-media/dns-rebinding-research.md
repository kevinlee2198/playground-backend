# DNS Rebinding Prevention — Research & Options

## The Problem

The URL resolution service validates that a user-supplied URL doesn't resolve to a private IP (SSRF prevention). However, there's a TOCTOU (time-of-check, time-of-use) gap:

1. **Check**: We resolve `evil.com` → `8.8.8.8` (public IP, passes validation)
2. **Use**: RestClient makes the HTTP request to `evil.com` → DNS resolves again → `127.0.0.1` (attacker changed the DNS record)

This is a **DNS rebinding attack**. The attacker controls a DNS server with a short TTL, returning a public IP on the first query and a private IP on the second.

## Why Naive IP Pinning Doesn't Work with HTTPS

The initial fix attempted to replace the hostname with the resolved IP in the URL:
```
https://1.2.3.4/path  (with Host: youtube.com header)
```

This breaks HTTPS because:
- **TLS certificate validation**: The cert is issued for `youtube.com`, not `1.2.3.4` — handshake fails
- **SNI (Server Name Indication)**: TLS sends `1.2.3.4` as the server name — the server may reject or serve the wrong certificate
- Java's `HttpClient` deliberately doesn't expose a custom `HostnameVerifier` API (JDK-8213309) to prevent weakening TLS

## Options

### Option A: `InetAddressResolverProvider` SPI (JEP 418)

Java 18+ (our project uses Java 25) provides a standard SPI for custom DNS resolution.

**How it works:**
- Implement `InetAddressResolverProvider` + `InetAddressResolver`
- Register via `META-INF/services/java.net.spi.InetAddressResolverProvider`
- When RestClient calls `InetAddress.getByName("youtube.com")`, our resolver returns the pre-validated IP
- The URL stays `https://youtube.com/...` so TLS/SNI works normally
- Use a `ThreadLocal<Map<String, InetAddress>>` to pass pinned IPs from the validation step to the resolver

**Pros:**
- Correct solution — no TOCTOU gap, TLS works, SNI works
- Standard Java SPI — no third-party dependencies
- Works with any HTTP client (RestClient, HttpClient, WebClient)

**Cons:**
- JVM-global (the resolver applies to ALL DNS resolution in the JVM, not just UrlResolutionService)
- Requires careful ThreadLocal management to avoid leaking pinned IPs across requests
- `META-INF/services` registration is static — can't conditionally enable
- More complex implementation and testing

**Risk:**
- If the ThreadLocal isn't cleaned up, subsequent unrelated HTTP requests could use stale pinned IPs
- If another library also registers an `InetAddressResolverProvider`, only one wins (first found by ServiceLoader)

### Option B: JVM DNS Cache TTL

Set `networkaddress.cache.ttl` to ensure the JVM caches DNS results long enough that the second resolution (by RestClient) returns the same IP we validated.

**How it works:**
- `Security.setProperty("networkaddress.cache.ttl", "30")` — cache DNS for 30 seconds
- Our validation resolves `evil.com` → `8.8.8.8`, JVM caches this
- RestClient resolves `evil.com` within 30 seconds → gets cached `8.8.8.8`
- Attacker's DNS change doesn't take effect until cache expires

**Pros:**
- Trivial to implement (one line of code)
- No architectural changes needed
- Works with any HTTP client

**Cons:**
- Not bulletproof — if the attacker sets TTL > 0 but < 30s and times the attack precisely, there's still a window
- Affects all DNS caching JVM-wide (may cause issues with services that need fresh DNS, e.g., failover)
- Default without SecurityManager is already 30s — so this may already be in effect
- Doesn't work if the JVM has a SecurityManager (caches forever by default)

**Risk:**
- False sense of security — reduces the window but doesn't eliminate it

### Option C: Thread-Local DNS Pinning via `InetAddressResolverProvider`

Combines Option A with scoped ThreadLocal storage for production-grade safety.

**How it works:**
```java
public class PinnedDnsResolver implements InetAddressResolver {
    private static final ThreadLocal<Map<String, InetAddress>> PINNED = ThreadLocal.withInitial(HashMap::new);

    public static void pin(String hostname, InetAddress address) {
        PINNED.get().put(hostname, address);
    }

    public static void clear() {
        PINNED.get().clear();
    }

    @Override
    public Stream<InetAddress> lookupByName(String host, LookupPolicy policy) {
        InetAddress pinned = PINNED.get().get(host);
        if (pinned != null) {
            return Stream.of(pinned);
        }
        // Fall through to default resolution
        return builtinResolver.lookupByName(host, policy);
    }
}
```

Usage in `UrlResolutionServiceImpl`:
```java
InetAddress resolved = InetAddress.getByName(hostname);
validateNotPrivate(resolved);
try {
    PinnedDnsResolver.pin(hostname, resolved);
    // RestClient resolves hostname → gets our pinned IP
    restClient.get().uri(originalUrl).retrieve()...
} finally {
    PinnedDnsResolver.clear();
}
```

**Pros:**
- Correct solution — no TOCTOU gap
- TLS/SNI works (URL uses original hostname)
- Scoped to the current thread — no cross-request leakage
- Works with virtual threads (ThreadLocal is per-virtual-thread)

**Cons:**
- JVM-global resolver registration (same as Option A)
- Requires `META-INF/services` file
- More complex than Option B
- Must handle the "fall through to default" case for non-pinned hostnames
- Redirect following needs to pin each new hostname

**Risk:**
- Virtual thread pinning: if a virtual thread is pinned to a platform thread during the HTTP call, the ThreadLocal is still correct (virtual threads have their own ThreadLocals)
- If `clear()` is not called (e.g., exception path), pinned IPs leak for the thread's lifetime. Use try-finally.

### Option D: Validate All Resolved IPs (OWASP Recommendation)

Instead of pinning a single IP, resolve ALL IPs for the hostname and validate every one of them. Then let RestClient resolve normally — if ANY of the IPs are private, reject the request.

**How it works:**
```java
InetAddress[] allAddresses = InetAddress.getAllByName(hostname);
for (InetAddress addr : allAddresses) {
    if (isPrivateIp(addr)) {
        throw new UrlResolutionException("SSRF blocked", SSRF_BLOCKED);
    }
}
// All IPs are safe — let RestClient resolve normally
// Even if DNS returns a different IP, we checked them all
```

**Pros:**
- Simple — no custom resolver, no ThreadLocal, no SPI registration
- No impact on other JVM components
- Handles round-robin DNS (multiple IPs per hostname)
- OWASP-recommended approach

**Cons:**
- Does NOT prevent DNS rebinding — the attacker returns `[8.8.8.8]` on first query and `[127.0.0.1]` on second query. We only validated the first set.
- Only works against static multi-homed hosts, not dynamic DNS attacks

**Risk:**
- This is defense-in-depth, not a complete fix. Useful as an additional check but doesn't solve the TOCTOU problem.

### Option E: Proxy-Based Approach (Stripe's Smokescreen)

Route all outbound HTTP requests through a local proxy that enforces IP restrictions.

**How it works:**
- Run a proxy (like [Smokescreen](https://github.com/stripe/smokescreen)) that blocks connections to private IPs
- Configure RestClient to use the proxy for all outbound requests
- The proxy does DNS resolution and enforces the IP policy at connect time — no TOCTOU gap

**Pros:**
- Bulletproof — the proxy controls the actual TCP connection
- Language/framework agnostic
- Battle-tested (Stripe uses this in production)
- Centralizes SSRF policy for all services

**Cons:**
- Requires deploying and maintaining a proxy service
- Adds network latency (extra hop)
- Over-engineered for a single feature in a v1 app
- Docker Compose complexity increases

### Option F–N: Extended Research (2026-03-23)

Additional options evaluated by research team:

| Option | Approach | Closes TOCTOU? | Verdict |
|--------|----------|:--------------:|---------|
| F | `java.net.http.HttpClient` SocketFactory | Impossible — no hook exists | Dead end |
| G | Netty/reactor-netty `AddressResolverGroup` | Yes | Wrong stack (reactive, we use MVC) |
| H | Apache HC5 `ConnectionSocketFactory` | **Yes** — validates IP at connect-time | **Selected (with I)** |
| I | Apache HC5 `DnsResolver` | **Yes** — per-client scoping | **Selected (with H)** |
| J | OkHttp `Dns` interface | Yes | Removed in Spring Framework 7 |
| K | Programmatic `ProxySelector` | Depends | Over-engineered |
| L | OS-level iptables egress rules | Yes | Defense-in-depth only |
| M | Existing Java SSRF library | None exist on Maven Central | N/A |
| N | ScopedValue (JEP 506) + Option C | Yes | Good but JVM-global; see below |

#### Option I+H: Apache HttpClient 5 DnsResolver + ConnectionSocketFactory

Use Apache HttpClient 5 as the HTTP client backend specifically for `UrlResolutionService`'s RestClient. Two validation layers work together:

**Layer 1 — Custom `DnsResolver`**: HC5 calls our resolver to get IPs before connecting. We validate all resolved IPs (incorporating Option D). The same resolved IPs are used for the TCP connection — no second DNS lookup, no TOCTOU gap.

**Layer 2 — Custom `ConnectionSocketFactory`**: Validates the IP at the exact moment of TCP connection, after DNS resolution. This is the Java equivalent of Go's `net.Dialer.Control` callback (used by Doyensec's `safeurl` library). Even if DNS resolution somehow returns a different IP, the socket factory catches it.

```
RestClient.get().uri("https://evil.com/path")
  │ (inside Apache HttpClient 5)
  ├─ DnsResolver.resolve("evil.com")           ← Layer 1: validate all IPs
  ├─ ConnectionSocketFactory.connectSocket()    ← Layer 2: validate at connect-time
  └─ TCP connection to validated IP
```

#### Option N: ScopedValue + InetAddressResolverProvider (considered, not selected)

Would use JEP 418 (InetAddressResolverProvider SPI) with JEP 506 (ScopedValue, final in Java 25) to pin DNS resolutions per-scope. Eliminates ThreadLocal leak risk. However:

- **JVM-global resolver** — affects all DNS in the JVM (Postgres, Keycloak, Cerbos, AWS). Mitigated by falling through to built-in resolver for non-pinned hostnames, but any bug in the fallback path could break unrelated services.
- **Thread-dependent** — only works if DNS resolution happens on the same thread that set the ScopedValue binding. Confirmed to work with `SimpleClientHttpRequestFactory` (uses `HttpURLConnection`, resolves on calling thread). Would silently break if switched to `JdkClientHttpRequestFactory` (DNS may resolve on executor thread).
- **ServiceLoader conflict** — only one `InetAddressResolverProvider` wins. If a dependency (e.g., dnsjava) also registers one, ours may not load.

#### Why I+H over N

| Concern | Option N (ScopedValue) | Option I+H (Apache HC5) |
|---------|----------------------|------------------------|
| Blast radius | JVM-global resolver | Per-client only |
| Validation layers | 1 (DNS pinning) | 3 (all-IPs + DNS + connect-time) |
| State management | ScopedValue scoping | None — pipeline handles it |
| Redirect protection | Must pin each hostname manually | Automatic — every connection goes through pipeline |
| oEmbed protection | Must ensure calls are inside ScopedValue scope | Automatic |
| HTTP client dependency | Must stay on `SimpleClientHttpRequestFactory` | Self-contained |
| New dependencies | None | `httpclient5` |

Option I+H is architecturally cleaner: the SSRF protection is self-contained within the HTTP client instance rather than a JVM-global intercept. Every outbound connection — redirects, oEmbed, OpenGraph — passes through both validation layers automatically with no manual scoping.

## Security Audit Findings (2026-03-23)

A security review of the current `UrlResolutionServiceImpl` identified these issues to fix alongside the I+H implementation:

**Critical:**
- IP pinning via `https://` + IP breaks TLS — `followRedirects` and `fetchOpenGraphData` silently fail on HTTPS (I+H eliminates this pattern entirely)
- `startLivestream` stores URLs with no SSRF validation (needs `validateUrl()` call)
- IPv6-mapped IPv4 bypass (`::ffff:127.0.0.1` may pass `isLoopbackAddress()` as `Inet6Address`)
- `getByName()` validates only first resolved IP — need `getAllByName()` (covered by I+H's DnsResolver)
- Broad `catch (Exception e)` in `fetchOpenGraphData`/`fetchOEmbedData` swallows `UrlResolutionException`

**High:**
- `validateScheme` uses `startsWith("https://")` instead of `URI.getScheme()` — should use parsed URI
- oEmbed URL injection via unescaped user URL in `String.format` — need `URLEncoder.encode()`
- IPv6 addresses produce malformed pinned URIs (missing brackets)
- Instagram app token in oEmbed URL could leak via exception messages

**Medium:**
- Unbounded `oEmbedCache` (needs size limit)
- No `Content-Type` check before parsing response as HTML
- Missing test coverage for IPv6 and edge-case IP ranges
- Missing IP ranges: `198.18.0.0/15`, documentation nets, `240.0.0.0/4`, broadcast

## References

- [OWASP SSRF Prevention Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Server_Side_Request_Forgery_Prevention_Cheat_Sheet.html)
- [JEP 418: Internet-Address Resolution SPI](https://openjdk.org/jeps/418)
- [JEP 506: Scoped Values (Final in Java 25)](https://openjdk.org/jeps/506)
- [InetAddressResolverProvider JDK 25](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/net/spi/InetAddressResolverProvider.html)
- [Apache HttpClient 5 DnsResolver](https://hc.apache.org/httpcomponents-client-5.4.x/current/httpclient5/apidocs/org/apache/hc/client5/http/DnsResolver.html)
- [Apache HttpClient 5 ConnectionSocketFactory](https://hc.apache.org/httpcomponents-client-5.4.x/current/httpclient5/apidocs/org/apache/hc/client5/http/socket/ConnectionSocketFactory.html)
- [Doyensec safeurl (Go) — DNS rebinding prevention via net.Dialer.Control](https://github.com/doyensec/safeurl)
- [Stripe Smokescreen](https://github.com/stripe/smokescreen)
- [Smokescreen square-bracket bypass (GHSA-qwrf-gfpj-qvj6)](https://github.com/stripe/smokescreen/security/advisories/GHSA-qwrf-gfpj-qvj6)
- [Stytch: Securing Identity APIs Against SSRF](https://stytch.com/blog/securing-identity-apis-against-ssrf/)
- [JDK-8213309: No custom hostname verifier in HttpClient](https://bugs.openjdk.org/browse/JDK-8213309)
- [Java DNS Cache TTL](https://medium.com/@avocadi/dns-cache-ttl-in-java-adb1c0525459)
- [GitLab SSRF DNS rebinding (HackerOne #632101)](https://hackerone.com/reports/632101)
- [CVE-2024-22243: Spring UriComponentsBuilder parser differential](https://spring.io/security/cve-2024-22243/)
- [Capital One breach — SSRF to AWS metadata](https://krebsonsecurity.com/2019/08/what-we-can-learn-from-the-capital-one-hack/)

## Decision

**Option I+H+D — Apache HttpClient 5 with custom `DnsResolver` + `ConnectionSocketFactory` + validate-all-IPs.**

Rationale:
1. **Per-client scoping** — SSRF protection is isolated to the `UrlResolutionService`'s RestClient. No JVM-global side effects on Postgres, Keycloak, Cerbos, or AWS connections.
2. **Three validation layers** — validate all resolved IPs (D), validate at DNS resolution (I), validate at connect-time (H). Belt-and-suspenders.
3. **Automatic coverage** — every outbound connection through the RestClient (redirects, oEmbed, OpenGraph) passes through both layers with no manual scoping or state management.
4. **Eliminates broken IP-pinning pattern** — the current `https://` + IP approach breaks TLS. With I+H, the URL retains the original hostname for correct TLS/SNI while the underlying connection uses validated IPs.
5. **One well-maintained dependency** — `org.apache.httpcomponents.client5:httpclient5` is widely used in the Spring ecosystem.

Implementation will also address the security audit findings (IPv6 validation, exception handling, oEmbed URL encoding, missing IP ranges).
