package net.akaritakai.stream.config;

import net.akaritakai.stream.UnitTests;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@Category(UnitTests.class)
public class ConfigDataTest {

    @Test
    public void toStringLeavesOutSecrets() {
        ConfigData config = ConfigData.builder()
                .apiKey("secret-api-key")
                .discordToken("secret-discord-token")
                .awsAccessKey("secret-aws-access")
                .awsSecretKey("secret-aws-secret")
                .discordWebhookUrl("https://discord.example/secret-webhook")
                .awsBucketName("visible-bucket")
                .build();

        String text = config.toString();

        assertFalse(text, text.contains("secret"));
        assertTrue(text, text.contains("visible-bucket"));
    }

    @Test
    public void trustedProxiesIsReadAsAListAndMissingMeansNull() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        assertEquals(List.of("127.0.0.1", "10.0.0.0/8"), mapper.readValue(
                "{\"trustedProxies\": [\"127.0.0.1\", \"10.0.0.0/8\"]}", ConfigData.class).getTrustedProxies());
        assertEquals(List.of(), mapper.readValue("{\"trustedProxies\": []}", ConfigData.class).getTrustedProxies());
        assertNull(mapper.readValue("{}", ConfigData.class).getTrustedProxies());
    }
}
