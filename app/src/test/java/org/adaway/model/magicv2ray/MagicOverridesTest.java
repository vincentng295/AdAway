package org.adaway.model.magicv2ray;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class MagicOverridesTest {
    private static final String TRAFFIC = "\"traffic\":{\"sniffing\":true,\"dnsViaProxy\":true,\"hijackDns\":true}";

    @Test
    public void withoutHosts_forcesTrafficOnly() {
        assertEquals("{" + TRAFFIC + "}", MagicOverrides.build(null));
        assertEquals("{" + TRAFFIC + "}", MagicOverrides.build(Collections.emptyMap()));
    }

    @Test
    public void hosts_areMergedWithAllAddresses() {
        Map<String, List<String>> hosts = new LinkedHashMap<>();
        hosts.put("ads.example.com", Arrays.asList("127.0.0.1", "::1"));
        hosts.put("track.example.org", Collections.singletonList("0.0.0.0"));
        assertEquals("{" + TRAFFIC + ",\"hosts\":{\"mode\":\"merge\",\"entries\":{"
                + "\"ads.example.com\":[\"127.0.0.1\",\"::1\"],\"track.example.org\":[\"0.0.0.0\"]}}}",
                MagicOverrides.build(hosts));
    }

    @Test
    public void invalidDomainsAndAddresses_areSkipped() {
        Map<String, List<String>> hosts = new LinkedHashMap<>();
        hosts.put("bad domain.com", Collections.singletonList("127.0.0.1"));
        hosts.put("quote\".com", Collections.singletonList("127.0.0.1"));
        hosts.put("noip.com", Collections.singletonList("999.1.1.1"));
        hosts.put("ok.com", Arrays.asList("not-an-ip", "127.0.0.1"));
        assertEquals("{" + TRAFFIC + ",\"hosts\":{\"mode\":\"merge\",\"entries\":{\"ok.com\":[\"127.0.0.1\"]}}}",
                MagicOverrides.build(hosts));
    }

    @Test
    public void tooManyHosts_keepsTheFirstOnes() {
        Map<String, List<String>> hosts = new LinkedHashMap<>();
        for (int i = 0; i < MagicOverrides.MAX_HOSTS + 50; i++) {
            hosts.put("h" + i + ".com", Collections.singletonList("127.0.0.1"));
        }
        String json = MagicOverrides.build(hosts);
        assertTrue(json.contains("\"h0.com\""));
        assertTrue(json.contains("\"h" + (MagicOverrides.MAX_HOSTS - 1) + ".com\""));
        assertFalse(json.contains("\"h" + MagicOverrides.MAX_HOSTS + ".com\""));
    }

    @Test
    public void extEntry_usesRedirectionAddresses() {
        String json = MagicOverrides.buildWithDat(null, "127.0.0.1", "::1");
        assertTrue(json, json.contains("\"ext:geoadaway.dat:adblock\":[\"127.0.0.1\",\"::1\"]"));
        assertTrue(json, json.contains("\"outboundTag\":\"block\""));
    }

    @Test
    public void extEntry_ipv6DisabledOrInvalid() {
        assertTrue(MagicOverrides.buildWithDat(null, "127.0.0.1", null)
                .contains("\"ext:geoadaway.dat:adblock\":[\"127.0.0.1\"]"));
        assertTrue(MagicOverrides.buildWithDat(null, "bad", "bad")
                .contains("\"ext:geoadaway.dat:adblock\":[\"0.0.0.0\",\"::\"]"));
    }

    @Test
    public void legacyFile_appendsEveryHostAsPlainEntry() throws Exception {
        Map<String, List<String>> redirected = new LinkedHashMap<>();
        redirected.put("my.example.com", Collections.singletonList("10.0.0.1"));
        java.io.StringWriter out = new java.io.StringWriter();
        int n = MagicOverrides.writeAllHosts(out, redirected,
                Arrays.asList("ads.example.com", "my.example.com", "bad host"), "127.0.0.1", "::1");
        String json = out.toString();
        assertEquals(2, n);
        assertTrue(json, json.contains("\"my.example.com\":[\"10.0.0.1\"]"));
        assertTrue(json, json.contains("\"ads.example.com\":[\"127.0.0.1\",\"::1\"]"));
        assertFalse(json, json.contains("ext:"));
        assertFalse(json, json.contains("bad host"));
    }

    @Test
    public void nodePicker_followsTheUsersNode() {
        assertEquals("nodeid://abc", NodePicker.pick(true, "selected", "nodeid://abc"));
        assertEquals(NodePicker.FREEDOM, NodePicker.pick(false, "selected", "nodeid://abc"));
        assertEquals(NodePicker.FREEDOM, NodePicker.pick(true, "direct", "freedom://localhost"));
        assertEquals(NodePicker.FREEDOM, NodePicker.pick(true, "session", "vless://hidden"));
        assertNull(NodePicker.fallback(true, true, false));
        assertEquals(NodePicker.FREEDOM, NodePicker.fallback(true, true, true));
        assertEquals(NodePicker.FREEDOM, NodePicker.fallback(true, false, false));
        assertTrue(NodePicker.isNodeId("chain://localhost/?hopList=nodeid%3A%2F%2Fx"));
        assertFalse(NodePicker.usableWithoutActivity("nodeid://abc"));
    }
}
