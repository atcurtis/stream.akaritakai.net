package net.akaritakai.stream.script;

import com.sun.net.httpserver.HttpServer;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.discord.DiscordManager;
import net.akaritakai.stream.models.quartz.TaskEntry;
import net.akaritakai.stream.models.quartz.TaskResult;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import javax.management.MBeanServer;
import javax.script.ScriptEngineManager;
import java.lang.management.ManagementFactory;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static net.akaritakai.stream.config.GlobalNames.discordManagerName;
import static org.junit.Assert.*;

/** Scripts reach the registered DiscordManager as discord, as they reach chat and the others. */
@Category(UnitTests.class)
public class ScriptDiscordTest {
    @Test
    public void scriptsPostThroughTheRegisteredDiscordManager() throws Exception {
        List<String> received = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            received.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        server.start();
        MBeanServer mBeans = ManagementFactory.getPlatformMBeanServer();
        mBeans.registerMBean(new DiscordManager("http://localhost:" + server.getAddress().getPort()
                + "/api/webhooks/7/token"), discordManagerName);
        try {
            ScriptManager manager = new ScriptManager(
                    new ScriptEngineManager().getEngineByMimeType("application/javascript"), new HashMap<>());
            TaskResult result = manager.executeTask(TaskEntry.builder().name("discord").group("test")
                    .code("discord.isConfigured() + ' ' + discord.post('Now Playing: test')").build(), Map.of());
            assertTrue("script failed: " + result.getException(), result.isSuccess());
            assertEquals("true true", result.getOutput());
            assertEquals(List.of("{\"content\":\"Now Playing: test\"}"), received);
        } finally {
            mBeans.unregisterMBean(discordManagerName);
            server.stop(0);
        }
    }
}
