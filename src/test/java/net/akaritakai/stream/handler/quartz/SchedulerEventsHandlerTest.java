package net.akaritakai.stream.handler.quartz;

import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServer;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.handler.BodyHandler;
import net.akaritakai.stream.UnitTests;
import net.akaritakai.stream.models.quartz.request.SchedulerEventsRequest;
import net.akaritakai.stream.scheduling.SchedulerEvents;
import net.akaritakai.stream.scheduling.TestDatabase;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.quartz.Job;
import org.quartz.JobBuilder;
import org.quartz.JobExecutionContext;
import org.quartz.JobKey;
import org.quartz.Scheduler;

import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.*;

@Category(UnitTests.class)
public class SchedulerEventsHandlerTest {
    public static class NoopJob implements Job {
        @Override
        public void execute(JobExecutionContext context) {
        }
    }

    private Vertx vertx;
    private HttpServer server;
    private HttpClient client;
    private Scheduler scheduler;
    private SchedulerEvents events;

    @Before
    public void setUp() throws Exception {
        vertx = Vertx.vertx();
        scheduler = TestDatabase.scheduler();
        events = new SchedulerEvents("handlerTest-" + System.nanoTime());
        events.attach(scheduler);
        Router router = Router.router(vertx);
        router.post("/quartz/events").handler(BodyHandler.create()).handler(new SchedulerEventsHandler(vertx,
                request -> "secret".equals(((SchedulerEventsRequest) request).getKey()), events));
        server = vertx.createHttpServer().requestHandler(router).listen(0)
                .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
        client = vertx.createHttpClient();
    }

    @After
    public void tearDown() throws Exception {
        events.detach(scheduler);
        vertx.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    /** Posts with key; body collects the response as it streams in, from its first chunk. */
    private HttpClientResponse post(String key, StringBuffer body) throws Exception {
        return client.request(HttpMethod.POST, server.actualPort(), "localhost", "/quartz/events")
                .compose(request -> request.send("{\"key\":\"" + key + "\"}"))
                .onSuccess(response -> response.handler((Buffer chunk) -> body.append(chunk.toString())))
                .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    private static void waitUntil(String what, BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (!condition.getAsBoolean() && System.currentTimeMillis() < deadline) {
            Thread.sleep(20);
        }
        assertTrue(what, condition.getAsBoolean());
    }

    @Test
    public void refusesAWrongKey() throws Exception {
        HttpClientResponse response = post("wrong", new StringBuffer());
        assertEquals(401, response.statusCode());
        assertEquals(0, events.subscriberCount());
    }

    @Test
    public void streamsEventsUntilTheClientGoesAway() throws Exception {
        StringBuffer body = new StringBuffer();
        HttpClientResponse response = post("secret", body);
        assertEquals(200, response.statusCode());

        waitUntil("should say it is connected: " + body, () -> body.toString().startsWith("{\"event\":\"connected\"}\n"));
        JobKey job = JobKey.jobKey("handler-events", "events-test");
        scheduler.addJob(JobBuilder.newJob(NoopJob.class).withIdentity(job).storeDurably().build(), true);
        try {
            waitUntil("should stream the job being added: " + body,
                    () -> body.toString().contains("{\"event\":\"jobAdded\",\"key\":\"events-test.handler-events\"}\n"));
        } finally {
            scheduler.deleteJob(job);
        }

        response.request().connection().close();
        waitUntil("closing the connection should unsubscribe", () -> events.subscriberCount() == 0);
    }
}
