package com.krumpy1337.badapple;

import com.krumpy1337.badapple.Local.Management.NodeyardWebhookClient;
import com.krumpy1337.badapple.Local.Management.NodeyardWebhookClient.DeployRequest;
import com.krumpy1337.badapple.Local.Management.NodeyardWebhookClient.DeployResponse;
import com.krumpy1337.badapple.Local.Management.NodeyardWebhookClient.FleetSnapshot;
import com.krumpy1337.badapple.Local.Management.NodeyardWebhookClient.QuotaSummary;
import com.krumpy1337.badapple.Local.Management.NodeyardWebhookClient.RemotePluginActionResponse;
import com.krumpy1337.badapple.Local.Management.NodeyardWebhookClient.RemotePluginListResponse;
import com.krumpy1337.badapple.Local.Management.NodeyardWebhookClient.RemotePluginSearchResponse;
import com.krumpy1337.badapple.Local.Management.NodeyardWebhookClient.ResourceTier;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SetupAndNodeyardTest {

    @Test
    void quotaSummaryValidatesSingleAndCombinedTiers() {
        QuotaSummary quota = new QuotaSummary(
                "plan-standard", "Standard",
                2, 3,
                4, 6,
                4096, 8192,
                32, 64
        );
        assertEquals(1, quota.remainingInstances());
        assertEquals(2, quota.remainingVcpus());
        assertEquals(4096, quota.remainingRamMb());
        assertEquals(32, quota.remainingDiskGb());

        assertTrue(quota.canFit(ResourceTier.SMALL_2G));
        assertTrue(quota.canFit(ResourceTier.MEDIUM_4G));
        assertFalse(quota.canFit(ResourceTier.LARGE_8G));

        // Combined server + proxy requires 2 instances
        assertFalse(quota.canFitMultiple(List.of(ResourceTier.SMALL_2G, ResourceTier.PROXY_1G)));
        List<String> reasons = quota.getShortfallReasons(2, 2, 3072, 28);
        assertEquals(1, reasons.size());
        assertTrue(reasons.get(0).contains("Instances"));

        List<String> largeShortfalls = quota.getShortfallReasons(ResourceTier.LARGE_8G);
        assertEquals(3, largeShortfalls.size()); // vCPU, RAM, Disk
    }

    @Test
    void linkPersistenceHotReloadAndSetupState(@TempDir Path tmp) throws Exception {
        NodeyardWebhookClient client = new NodeyardWebhookClient(null, null, tmp.toFile());
        assertFalse(client.isLinked());
        assertTrue(client.isFirstTimeSetupNeeded());

        assertThrows(IllegalArgumentException.class, () ->
                client.saveLink("http://example.com/hook", "tok", "inst-1"));

        client.saveLink("https://panel.krumpy.xyz/api/webhooks/badapple/", "secret-tok-123", "inst-1");
        assertTrue(client.isLinked());
        assertEquals("https://panel.krumpy.xyz/api/webhooks/badapple", client.getWebhookUrl());
        assertEquals("inst-1", client.getInstanceId());

        // Simulate external SFTP/guest write to nodeyard-link.yml
        File linkFile = tmp.resolve("nodeyard-link.yml").toFile();
        Thread.sleep(20);
        Files.writeString(linkFile.toPath(),
                "webhookUrl: http://127.0.0.1:9999/api/webhooks/badapple\ntoken: updated-tok\ninstanceId: inst-2\n",
                StandardCharsets.UTF_8);
        assertTrue(linkFile.setLastModified(System.currentTimeMillis() + 2000L));
        assertEquals("http://127.0.0.1:9999/api/webhooks/badapple", client.getWebhookUrl());
        assertEquals("inst-2", client.getInstanceId());

        client.markDismissed(true);
        assertFalse(client.isFirstTimeSetupNeeded());
        assertFalse(client.isSetupCompleted());

        client.markCompleted("9cx_");
        assertTrue(client.isSetupCompleted());
        assertFalse(client.isFirstTimeSetupNeeded());

        client.clearLink();
        assertFalse(client.isLinked());
    }

    @Test
    void webhookClientParsesStatusAndDispatchesDeploy(@TempDir Path tmp) throws Exception {
        AtomicReference<String> seenAuth = new AtomicReference<>("");
        AtomicReference<String> seenDeployBody = new AtomicReference<>("");

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/webhooks/badapple/status", exchange -> {
            seenAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            String json = """
                    {
                      "instanceId": "inst-smp",
                      "currentProxyId": "inst-proxy",
                      "quota": {
                        "planId": "plan-pro",
                        "planName": "Pro",
                        "usedInstances": 2,
                        "maxInstances": 5,
                        "usedVcpus": 3,
                        "maxVcpus": 8,
                        "usedRamMb": 5120,
                        "maxRamMb": 16384,
                        "usedDiskGb": 44,
                        "maxDiskGb": 200
                      },
                      "servers": [
                        {
                          "instanceId": "inst-proxy",
                          "name": "velocity01",
                          "software": "velocity",
                          "version": "3.4.0",
                          "profile": "velocity",
                          "status": "running",
                          "bootstrapStatus": "ready",
                          "vcpus": 1,
                          "ramMb": 1024,
                          "diskGb": 12
                        },
                        {
                          "instanceId": "inst-smp",
                          "name": "mc-smp",
                          "software": "paper",
                          "version": "1.21.4",
                          "profile": "smp",
                          "status": "running",
                          "bootstrapStatus": "ready",
                          "vcpus": 2,
                          "ramMb": 4096,
                          "diskGb": 32,
                          "onlinePlayers": 4,
                          "maxPlayers": 100,
                          "linkedProxyId": "inst-proxy",
                          "linkedProxyName": "velocity01",
                          "velocityAlias": "smp"
                        }
                      ]
                    }
                    """;
            byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.createContext("/api/webhooks/badapple/deploy", exchange -> {
            seenDeployBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String json = """
                    {
                      "ok": true,
                      "message": "Deploying minigame-1 and linking to velocity01",
                      "instanceId": "inst-mini-1",
                      "proxyInstanceId": "inst-proxy",
                      "velocityAlias": "minigame-1",
                      "status": "provisioning"
                    }
                    """;
            byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(202, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        try {
            int port = server.getAddress().getPort();
            NodeyardWebhookClient client = new NodeyardWebhookClient(null, null, tmp.toFile());
            client.saveLink("http://127.0.0.1:" + port + "/api/webhooks/badapple", "ny_hook_abc", "inst-smp");

            FleetSnapshot snap = client.fetchStatusAsync().get(5, TimeUnit.SECONDS);
            assertEquals("Bearer ny_hook_abc", seenAuth.get());
            assertTrue(snap.reachable());
            assertNotNull(snap.quota());
            assertEquals("Pro", snap.quota().planName());
            assertEquals(3, snap.quota().remainingInstances());
            assertEquals(2, snap.servers().size());
            assertEquals("velocity01", snap.servers().get(0).name());
            assertEquals("smp", snap.servers().get(1).velocityAlias());

            DeployResponse dep = client.deployServerAsync(new DeployRequest(
                    "minigame-1", "minigame", "paper", "",
                    1, 2048, 16, true, "inst-proxy", "minigame-1", false, ""
            )).get(5, TimeUnit.SECONDS);
            assertTrue(dep.ok());
            assertEquals("inst-mini-1", dep.instanceId());
            assertEquals("minigame-1", dep.velocityAlias());
            assertTrue(seenDeployBody.get().contains("\"profile\":\"minigame\""));
            assertTrue(seenDeployBody.get().contains("\"autoConnectVelocity\":true"));
            assertTrue(seenDeployBody.get().contains("\"syncClusterPlugins\":true"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void parsesRemotePluginListSearchAndActionResponses() {
        RemotePluginListResponse list = NodeyardWebhookClient.parseRemotePluginList(200, """
                {
                  "ok": true,
                  "serverName": "minigame-1",
                  "software": "paper",
                  "version": "26.4.1",
                  "plugins": [
                    {
                      "file": "BadApple-2.7.0.jar",
                      "enabled": true,
                      "size": 2048000,
                      "managed": false,
                      "project": { "id": "WBjuXEVa", "slug": "badapple-krumpy1337", "title": "BadApple", "version": "2.7.0" }
                    },
                    {
                      "file": "ViaVersion.jar.disabled",
                      "enabled": false,
                      "size": 512000,
                      "managed": false,
                      "project": null
                    }
                  ]
                }
                """);
        assertTrue(list.ok());
        assertEquals("minigame-1", list.serverName());
        assertEquals(2, list.plugins().size());
        assertEquals("BadApple", list.plugins().get(0).title());
        assertFalse(list.plugins().get(1).enabled());

        RemotePluginSearchResponse search = NodeyardWebhookClient.parseRemotePluginSearch(200, """
                {
                  "ok": true,
                  "total": 1,
                  "relaxedVersion": true,
                  "projects": [
                    { "id": "P1OZGk5p", "slug": "viaversion", "title": "ViaVersion", "description": "Multi-version", "author": "Myles", "downloads": 9001 }
                  ]
                }
                """);
        assertTrue(search.ok());
        assertTrue(search.relaxedVersion());
        assertEquals("P1OZGk5p", search.projects().get(0).id());
        assertEquals(9001L, search.projects().get(0).downloads());

        RemotePluginActionResponse action = NodeyardWebhookClient.parseRemotePluginAction(200, """
                {
                  "ok": true,
                  "message": "Synced 2 plugin(s) and restarted.",
                  "files": ["BadApple-2.7.0.jar", "ViaVersion.jar"],
                  "restarted": true
                }
                """);
        assertTrue(action.ok());
        assertTrue(action.restarted());
        assertEquals(2, action.files().size());
        assertEquals("ViaVersion.jar", action.files().get(1));
    }
}
