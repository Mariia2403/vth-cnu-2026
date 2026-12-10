package ua.cdu.edu.fotius.fspm.valorant.analytics;

import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import org.jdbi.v3.core.Jdbi;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.rest.HealthController;

import static org.junit.jupiter.api.Assertions.*;

class HealthControllerDownTest {

    @Test
    @DisplayName("GIVEN database is unreachable WHEN GET /api/v1/health THEN 503 DOWN and database DOWN")
    void healthReportsDownWhenDatabaseIsUnreachable() {
        
        Jdbi brokenDb = Jdbi.create(
                "jdbc:postgresql://localhost:1/analytics_db?connectTimeout=2", "nobody", "nothing");
        HealthController controller = new HealthController(brokenDb);

        HttpResponse<HealthController.HealthResponse> res = controller.health();

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, res.getStatus());
        assertNotNull(res.body());
        assertEquals("DOWN", res.body().status());
        assertEquals("match-analytics-service", res.body().service());
        assertEquals("DOWN", res.body().database());
    }
}