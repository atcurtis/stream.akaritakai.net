package net.akaritakai.stream.chat;

import static org.junit.Assert.assertEquals;

import java.lang.management.ManagementFactory;
import java.util.UUID;
import javax.management.MBeanServer;
import javax.management.ObjectName;
import javax.management.StandardEmitterMBean;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.chat.request.ChatSendRequest;
import net.akaritakai.stream.scheduling.ChatEnableJobTest.FakeChat;
import net.akaritakai.stream.scheduling.Utils;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;

/** chatSendRequestBuilder() works on the JMX proxy that jobs and scripts get as the chat manager (their "chat"). */
@Category(UnitTests.class)
public class ChatSendRequestBuilderTest {
    private ObjectName name;
    private ChatManagerMBean chat;

    @Before
    public void setUp() throws Exception {
        MBeanServer server = ManagementFactory.getPlatformMBeanServer();
        name = new ObjectName("net.akaritakai.stream:type=ChatSendRequestBuilderTest,id=" + UUID.randomUUID());
        FakeChat fake = new FakeChat();
        server.registerMBean(new StandardEmitterMBean(fake, ChatManagerMBean.class, fake), name);
        chat = Utils.beanProxy(name, ChatManagerMBean.class);
    }

    @After
    public void tearDown() throws Exception {
        ManagementFactory.getPlatformMBeanServer().unregisterMBean(name);
    }

    @Test
    public void theProxyGivesABuilder() {
        ChatSendRequest request = chat.chatSendRequestBuilder().nickname("bot").message("hello").build();
        assertEquals("bot", request.getNickname());
        assertEquals("hello", request.getMessage());
    }
}
