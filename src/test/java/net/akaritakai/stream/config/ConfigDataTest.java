package net.akaritakai.stream.config;

import net.akaritakai.stream.UnitTests;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import static org.junit.Assert.assertFalse;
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
}
