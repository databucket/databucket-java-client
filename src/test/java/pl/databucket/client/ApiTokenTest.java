package pl.databucket.client;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An API token (Databucket 4.3.0+): its end read from the answers, a clear message when it is refused. */
class ApiTokenTest {

    private HttpServer server;
    private volatile int status = 200;
    private volatile String expires;
    private volatile String authorization;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/task-schedules/run", exchange -> {
            authorization = exchange.getRequestHeaders().getFirst("Authorization");
            exchange.getRequestBody().readAllBytes();
            byte[] body = (status == 200 ? "{\"keyword\": \"k\", \"jobs\": []}" : "{\"message\": \"Unauthorized\"}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            if (expires != null)
                exchange.getResponseHeaders().add(Databucket.TOKEN_EXPIRES_HEADER, expires);
            exchange.sendResponseHeaders(status, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private Databucket client() {
        return Databucket.builder("http://127.0.0.1:" + server.getAddress().getPort()).token("dbk_secret").build();
    }

    @Test
    void sends_the_api_token_and_reads_when_it_expires() {
        Instant end = Instant.now().plus(5, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MILLIS);
        expires = end.toString();
        Databucket databucket = client();

        assertNull(databucket.tokenExpiresAt());
        databucket.previewJobs("k");

        assertEquals("Bearer dbk_secret", authorization);
        assertEquals(end, databucket.tokenExpiresAt());
    }

    @Test
    void a_refused_token_says_why() {
        status = 401;

        DatabucketException e = assertThrows(DatabucketException.class, () -> client().previewJobs("k"));

        assertEquals(401, e.getStatus());
        assertTrue(e.getMessage().contains("API token expired or was revoked"), e.getMessage());
    }
}
