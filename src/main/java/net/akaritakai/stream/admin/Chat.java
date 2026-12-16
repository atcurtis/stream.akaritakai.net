package net.akaritakai.stream.admin;

import io.vertx.core.json.JsonObject;
import net.akaritakai.stream.config.Options;
import net.akaritakai.stream.config.ShutdownAction;
import net.akaritakai.stream.debug.TouchTimer;

import java.util.Stack;
import java.util.concurrent.CompletableFuture;

public class Chat extends AbstractCommand{
    public Chat(TouchTimer startTimer, Options opt, CompletableFuture<Void> shutdown, Stack<ShutdownAction> shutdownActions) {
        super(startTimer, opt, shutdown, shutdownActions);
    }

    public void clear() throws Exception {
        log.info("Clear response: {}", simple("/chat/clear"));
    }

    public void enable() throws Exception {
        log.info("Enable response: {}", simple("/chat/enable"));
    }

    public void disable() throws Exception {
        log.info("Disable response: {}", simple("/chat/disable"));
    }

    private String writeOrCmd(String path, String nick, String text) throws Exception {
        return post(path, JsonObject.of(
                "key", opt.apiKey,
                "messageType", "TEXT",
                "nickname", nick,
                "message", text));
    }

    public void write() throws Exception {
        log.info("Write response: {}", writeOrCmd("/chat/write",
                opt.nickname, String.join(" ", opt.text)));
    }

    public void cmd() throws Exception {
        log.info("Cmd response: {}", writeOrCmd("/chat/cmd",
                opt.nickname, String.join(" ", opt.text)));
    }

    /** Saves a custom emoji, as the dashboard's Emojis tab does. */
    public void setemoji() throws Exception {
        log.info("Setemoji response: {}", post("/chat/emoji", JsonObject.of(
                "key", opt.apiKey,
                "emoji", JsonObject.of("name", opt.nickname, "url", opt.emoji))));
    }
}
