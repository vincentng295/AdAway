package org.adaway.model.magicv2ray;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Builds the {@code overrides} JSON AdAway sends to Magic V2Ray (connect API, level 2).
 *
 * <pre>
 * traffic.sniffing   = true     forced on: Xray sniffs the real domain of every connection
 * traffic.dnsViaProxy = true    forced on: DNS queries go through the proxy (the node in use)
 * traffic.hijackDns  = true     forced on: Xray's DNS module answers every DNS query of the device,
 *                               which is what makes the {@code hosts} entries below effective
 * hosts.mode         = "merge"  AdAway's entries are added on top of the user's own custom hosts
 * hosts.entries      = { domain: [ip, ...] }   the AdAway hosts (blocked and redirected hosts)
 * </pre>
 *
 * Magic V2Ray accepts at most {@link #MAX_HOSTS} domains and {@link #MAX_IPS} addresses per domain, and drops
 * silently anything else, so this class never produces more and skips what Magic V2Ray would reject. Plain JSON
 * text on purpose: no Android dependency, so the host tests can check it. Domains and addresses are checked against
 * a character whitelist, so nothing needs escaping.
 */
public final class MagicOverrides {
    /** Max domains of {@code hosts.entries} that Magic V2Ray applies. */
    public static final int MAX_HOSTS = 2000;
    /** Max addresses per domain that Magic V2Ray applies. */
    public static final int MAX_IPS = 8;
    /** Max size of the decoded overrides that Magic V2Ray accepts is 256 KB: stay far below. */
    static final int MAX_JSON_CHARS = 200 * 1024;

    private static final Pattern DOMAIN = Pattern.compile("[A-Za-z0-9*_.-]{1,253}");
    private static final Pattern IPV4 = Pattern.compile("(?:\\d{1,3}\\.){3}\\d{1,3}");
    private static final Pattern IPV6 = Pattern.compile("[0-9A-Fa-f:.]{2,45}");

    /** The traffic section on its own (no hosts). */
    static final String TRAFFIC = "\"traffic\":{\"sniffing\":true,\"dnsViaProxy\":true,\"hijackDns\":true}";

    private MagicOverrides() {
    }

    /** Routing rule + hosts entry that point at the on-device {@code geoadaway.dat} (API level 3 {@code assets}). */
    static final String EXT = "ext:" + GeoSiteWriter.FILE_NAME + ":" + GeoSiteWriter.TAG;

    /**
     * Level 3 variant: blocked hosts live in the custom {@code geoadaway.dat} (no count limit). The hosts entry is
     * <pre>"ext:geoadaway.dat:adblock": [redirectionIpv4, redirectionIpv6]</pre>
     * i.e. blocked hosts resolve to the user's redirection addresses (AdAway preferences, default 127.0.0.1 / ::1).
     * A {@code block} routing rule on the same {@code ext:} also drops sniffed connections that skip the hosts
     * (DoH, hard-coded IPs). The user's redirected hosts stay as plain entries.
     *
     * @param redirectionIpv4 IPv4 the blocked hosts resolve to ({@code 0.0.0.0} when invalid or empty)
     * @param redirectionIpv6 IPv6 the blocked hosts resolve to, or {@code null} / empty when IPv6 is disabled
     */
    public static String buildWithDat(Map<String, List<String>> redirected, String redirectionIpv4, String redirectionIpv6) {
        Map<String, List<String>> hosts = new java.util.LinkedHashMap<>();
        if (redirected != null) hosts.putAll(redirected);
        List<String> ips = new java.util.ArrayList<>(2);
        ips.add(redirectionIpv4 != null && IPV4.matcher(redirectionIpv4).matches() && isAddress(redirectionIpv4)
                ? redirectionIpv4 : "0.0.0.0");
        if (redirectionIpv6 != null && !redirectionIpv6.isEmpty()) {
            ips.add(isAddress(redirectionIpv6) && redirectionIpv6.indexOf(':') >= 0 ? redirectionIpv6 : "::");
        }
        hosts.put(EXT, ips);
        String json = build(hosts);
        return json.substring(0, json.length() - 1)
                + ",\"routing\":{\"mode\":\"prepend\",\"rules\":[{\"domain\":\"" + EXT
                + "\",\"outboundTag\":\"block\",\"remarks\":\"AdAway\"}]}}";
    }

    /**
     * Legacy variant for Magic V2Ray up to versionCode 219 (no {@code ext:} keys in hosts): EVERY host is written as a
     * plain entry, the user's redirected hosts first, then each blocked host pointing at the redirection addresses.
     * Meant for {@code overridesUri} (64 MB ceiling, no count limit): it is streamed, a big list is never held as one
     * string.
     *
     * @param redirected      the user's own redirected hosts (domain -&gt; addresses)
     * @param blocked         blocked hosts (a host also present in {@code redirected} keeps the redirection)
     * @param redirectionIpv4 IPv4 the blocked hosts resolve to ({@code 0.0.0.0} when invalid or empty)
     * @param redirectionIpv6 IPv6 the blocked hosts resolve to, or {@code null} / empty when IPv6 is disabled
     * @return the number of host entries written
     */
    public static int writeAllHosts(java.io.Writer out, Map<String, List<String>> redirected,
                                    java.util.Collection<String> blocked,
                                    String redirectionIpv4, String redirectionIpv6) throws java.io.IOException {
        String ips = blockedAddresses(redirectionIpv4, redirectionIpv6);
        out.write("{" + TRAFFIC + ",\"hosts\":{\"mode\":\"merge\",\"entries\":{");
        int count = 0;
        java.util.Set<String> seen = new java.util.HashSet<>();
        if (redirected != null) {
            for (Map.Entry<String, List<String>> host : redirected.entrySet()) {
                String domain = host.getKey();
                if (domain == null || !DOMAIN.matcher(domain).matches() || host.getValue() == null) continue;
                StringBuilder list = new StringBuilder();
                int n = 0;
                for (String ip : host.getValue()) {
                    if (n >= MAX_IPS) break;
                    if (!isAddress(ip)) continue;
                    if (n++ > 0) list.append(',');
                    list.append('"').append(ip).append('"');
                }
                if (n == 0 || !seen.add(domain)) continue;
                if (count++ > 0) out.write(',');
                out.write('"' + domain + "\":[" + list + ']');
            }
        }
        if (blocked != null) {
            for (String domain : blocked) {
                if (domain == null || !DOMAIN.matcher(domain).matches() || !seen.add(domain)) continue;
                if (count++ > 0) out.write(',');
                out.write('"' + domain + "\":[" + ips + ']');
            }
        }
        out.write("}}}");
        return count;
    }

    /** {@code "v4"[,"v6"]} (JSON array body) the blocked hosts resolve to. */
    private static String blockedAddresses(String redirectionIpv4, String redirectionIpv6) {
        String v4 = redirectionIpv4 != null && IPV4.matcher(redirectionIpv4).matches() && isAddress(redirectionIpv4)
                ? redirectionIpv4 : "0.0.0.0";
        StringBuilder sb = new StringBuilder("\"").append(v4).append('"');
        if (redirectionIpv6 != null && !redirectionIpv6.isEmpty()) {
            sb.append(",\"").append(isAddress(redirectionIpv6) && redirectionIpv6.indexOf(':') >= 0
                    ? redirectionIpv6 : "::").append('"');
        }
        return sb.toString();
    }

    /** Overrides without any host entry. */
    public static String withoutHosts() {
        return "{" + TRAFFIC + "}";
    }

    /**
     * @param hosts domain -&gt; addresses, in priority order: when there are more than {@link #MAX_HOSTS} domains, the
     *              first ones win
     * @return the overrides JSON text, with the hosts section only when at least one entry is valid
     */
    public static String build(Map<String, List<String>> hosts) {
        StringBuilder entries = new StringBuilder();
        int count = 0;
        if (hosts != null) {
            for (Map.Entry<String, List<String>> host : hosts.entrySet()) {
                if (count >= MAX_HOSTS) break;
                String domain = host.getKey();
                if (domain == null || !(EXT.equals(domain) || DOMAIN.matcher(domain).matches())) continue;
                StringBuilder ips = new StringBuilder();
                int ipCount = 0;
                if (host.getValue() != null) {
                    for (String ip : host.getValue()) {
                        if (ipCount >= MAX_IPS) break;
                        if (!isAddress(ip)) continue;
                        if (ipCount > 0) ips.append(',');
                        ips.append('"').append(ip).append('"');
                        ipCount++;
                    }
                }
                if (ipCount == 0) continue;
                if (entries.length() + domain.length() + ips.length() > MAX_JSON_CHARS) break;
                if (count > 0) entries.append(',');
                entries.append('"').append(domain).append("\":[").append(ips).append(']');
                count++;
            }
        }
        StringBuilder json = new StringBuilder("{").append(TRAFFIC);
        if (count > 0) {
            json.append(",\"hosts\":{\"mode\":\"merge\",\"entries\":{").append(entries).append("}}");
        }
        return json.append('}').toString();
    }

    /** Light check of an IPv4 / IPv6 literal (Magic V2Ray skips the invalid ones anyway). */
    static boolean isAddress(String ip) {
        if (ip == null) return false;
        if (IPV4.matcher(ip).matches()) {
            for (String part : ip.split("\\.")) {
                if (Integer.parseInt(part) > 255) return false;
            }
            return true;
        }
        return ip.indexOf(':') >= 0 && IPV6.matcher(ip).matches();
    }
}
