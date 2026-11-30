package ua.cdu.edu.fotius.fspm.valorant.roster;

import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.client.HttpClient;
import io.micronaut.http.client.annotation.Client;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import ua.cdu.edu.fotius.fspm.valorant.roster.infrastructure.rest.HealthController;

import static org.junit.jupiter.api.Assertions.*;

@MicronautTest
class HealthControllerTest {

    @Inject
    @Client("/")
    HttpClient client;

    @Test
    @DisplayName("GIVEN running roster-service WHEN GET /api/v1/health without token THEN 200 UP and database UP")
    void healthIsPublicAndReportsDatabase() {
        var res = client.toBlocking().exchange(
                HttpRequest.GET("/api/v1/health"), HealthController.HealthResponse.class);

        assertEquals(HttpStatus.OK, res.getStatus());
        assertNotNull(res.body());
        assertEquals("UP", res.body().status());
        assertEquals("roster-service", res.body().service());
        assertEquals("UP", res.body().database());
    }
}
