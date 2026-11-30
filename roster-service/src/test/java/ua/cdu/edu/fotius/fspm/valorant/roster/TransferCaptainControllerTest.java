package ua.cdu.edu.fotius.fspm.valorant.roster;

import io.micronaut.core.type.Argument;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.client.HttpClient;
import io.micronaut.http.client.annotation.Client;
import io.micronaut.http.client.exceptions.HttpClientResponseException;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.jdbi.v3.core.Jdbi;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import ua.cdu.edu.fotius.fspm.valorant.roster.infrastructure.rest.RosterController;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Error cases and domain invariants of PUT /api/v1/rosters/{id}/captain
 * (RosterController.transferCaptain).
 *
 * Fixture: roster r-tc-001 in DRAFT, captain p-001, members p-001 (jett) and p-002 (omen).
 * p-003 exists as a player but is NOT in this roster; p-999 does not exist at all.
 */
@MicronautTest
@DisplayName("PUT /api/v1/rosters/{id}/captain")
class TransferCaptainControllerTest {

    private static final String ROSTER_ID = "r-tc-001";

    @Inject
    @Client("/")
    HttpClient client;

    @Inject
    Jdbi jdbi;

    private String token;

    @BeforeEach
    void setUp() {
        jdbi.useHandle(handle -> {
            handle.createUpdate("INSERT INTO rosters (id, captain_id, map_name, status) VALUES (:id, 'p-001', 'Ascent', 'DRAFT')")
                .bind("id", ROSTER_ID).execute();
            handle.createUpdate("INSERT INTO roster_members (id, roster_id, slot, player_id, agent_key, role_type) VALUES ('m-tc-1', :id, 1, 'p-001', 'jett', 'CAPTAIN')")
                .bind("id", ROSTER_ID).execute();
            handle.createUpdate("INSERT INTO roster_members (id, roster_id, slot, player_id, agent_key, role_type) VALUES ('m-tc-2', :id, 2, 'p-002', 'omen', 'PLAYER')")
                .bind("id", ROSTER_ID).execute();
        });
        token = login();
    }

    @AfterEach
    void tearDown() {
        jdbi.useHandle(handle -> {
            handle.createUpdate("DELETE FROM roster_members WHERE roster_id = :id").bind("id", ROSTER_ID).execute();
            handle.createUpdate("DELETE FROM rosters WHERE id = :id").bind("id", ROSTER_ID).execute();
        });
    }

    // ---------- happy path (baseline for the error cases) ----------

    @Test
    @DisplayName("GIVEN captain p-001 WHEN transferring to member p-002 THEN 200 and p-002 now sees transfer_captain")
    void transferToMemberSucceeds() {
        var res = client.toBlocking().exchange(transferRequest(ROSTER_ID, "p-001", "p-002"));
        assertEquals(HttpStatus.OK, res.getStatus());

        String asNewCaptain = getRoster("p-002");
        assertTrue(asNewCaptain.contains("\"captainId\":\"p-002\""), asNewCaptain);
        assertTrue(asNewCaptain.contains("\"transfer_captain\""), "new captain must get the link: " + asNewCaptain);

        String asOldCaptain = getRoster("p-001");
        assertFalse(asOldCaptain.contains("\"transfer_captain\""), "old captain must lose the link: " + asOldCaptain);
    }

    // ---------- 403: actor is not the current captain ----------

    @Test
    @DisplayName("GIVEN actor p-002 is not the captain WHEN transferring THEN 403 FORBIDDEN_NOT_CAPTAIN")
    void nonCaptainCannotTransfer() {
        var ex = expectError(transferRequest(ROSTER_ID, "p-002", "p-003"));
        assertErrorDto(ex, HttpStatus.FORBIDDEN, "FORBIDDEN_NOT_CAPTAIN");
    }

    // ---------- 404 / 400: bad target ----------

    @Test
    @DisplayName("GIVEN p-003 exists but is not in this roster WHEN transferring THEN 404 NOT_FOUND_MEMBER")
    void targetNotInRoster() {
        var ex = expectError(transferRequest(ROSTER_ID, "p-001", "p-003"));
        assertErrorDto(ex, HttpStatus.NOT_FOUND, "NOT_FOUND_MEMBER");
    }

    @Test
    @DisplayName("GIVEN p-999 does not exist at all WHEN transferring THEN 404 NOT_FOUND_MEMBER")
    void targetDoesNotExist() {
        var ex = expectError(transferRequest(ROSTER_ID, "p-001", "p-999"));
        assertErrorDto(ex, HttpStatus.NOT_FOUND, "NOT_FOUND_MEMBER");
    }

    @Test
    @DisplayName("GIVEN unknown roster id WHEN transferring THEN 404 ROSTER_NOT_FOUND")
    void rosterDoesNotExist() {
        var ex = expectError(transferRequest("r-does-not-exist", "p-001", "p-002"));
        assertErrorDto(ex, HttpStatus.NOT_FOUND, "ROSTER_NOT_FOUND");
    }

    @Test
    @DisplayName("GIVEN captain transfers to himself WHEN transferring THEN 400 SELF_CAPTAIN_TRANSFER")
    void selfTransferIsRejected() {
        var ex = expectError(transferRequest(ROSTER_ID, "p-001", "p-001"));
        assertErrorDto(ex, HttpStatus.BAD_REQUEST, "SELF_CAPTAIN_TRANSFER");
    }

    @Test
    @DisplayName("GIVEN blank newCaptainId WHEN transferring THEN 400 VALIDATION_ERROR as ErrorDto")
    void blankNewCaptainIdIsRejected() {
        var ex = expectError(transferRequest(ROSTER_ID, "p-001", ""));
        assertErrorDto(ex, HttpStatus.BAD_REQUEST, "VALIDATION_ERROR");
    }

    // ---------- 409: wrong roster state ----------

    @Test
    @DisplayName("GIVEN roster is LOCKED WHEN captain transfers THEN 409 ROSTER_NOT_IN_DRAFT")
    void lockedRosterConflict() {
        setStatus("LOCKED");
        var ex = expectError(transferRequest(ROSTER_ID, "p-001", "p-002"));
        assertErrorDto(ex, HttpStatus.CONFLICT, "ROSTER_NOT_IN_DRAFT");
    }

    @Test
    @DisplayName("GIVEN roster is ARCHIVED WHEN captain transfers THEN 409 ROSTER_NOT_IN_DRAFT")
    void archivedRosterConflict() {
        setStatus("ARCHIVED");
        var ex = expectError(transferRequest(ROSTER_ID, "p-001", "p-002"));
        assertErrorDto(ex, HttpStatus.CONFLICT, "ROSTER_NOT_IN_DRAFT");
    }

    // ---------- helpers ----------

    private HttpRequest<RosterController.TransferCaptainRequest> transferRequest(String rosterId, String actorId, String newCaptainId) {
        return HttpRequest.PUT("/api/v1/rosters/" + rosterId + "/captain",
                new RosterController.TransferCaptainRequest(newCaptainId))
            .header("X-Player-Id", actorId)
            .header("Authorization", "Bearer " + token);
    }

    private HttpClientResponseException expectError(HttpRequest<?> request) {
        return assertThrows(HttpClientResponseException.class,
            () -> client.toBlocking().exchange(request, Argument.of(String.class), Argument.of(String.class)));
    }

    /** Status + standard ErrorDto {code, message} + no Java internals leaked to the client. */
    private void assertErrorDto(HttpClientResponseException ex, HttpStatus expectedStatus, String expectedCode) {
        assertEquals(expectedStatus, ex.getStatus());
        String body = ex.getResponse().getBody(String.class).orElse("");
        assertTrue(body.contains("\"code\":\"" + expectedCode + "\""), "expected ErrorDto code " + expectedCode + ", got: " + body);
        assertTrue(body.contains("\"message\":"), "ErrorDto must have a message: " + body);
        assertFalse(body.contains("Exception"), "exception class leaked: " + body);
        assertFalse(body.contains("at ua.cdu"), "stack trace leaked: " + body);
    }

    private void setStatus(String status) {
        jdbi.useHandle(handle -> handle.createUpdate("UPDATE rosters SET status = :s WHERE id = :id")
            .bind("s", status).bind("id", ROSTER_ID).execute());
    }

    private String getRoster(String viewerId) {
        var req = HttpRequest.GET("/api/v1/rosters/" + ROSTER_ID)
            .header("X-Player-Id", viewerId)
            .header("Authorization", "Bearer " + token);
        return client.toBlocking().retrieve(req);
    }

    private String login() {
        var req = HttpRequest.POST("/api/v1/auth/login", "{\"playerTag\":\"ProGamer#EUW\",\"pin\":\"1234\"}")
            .header("Content-Type", "application/json");
        String body = client.toBlocking().retrieve(req);
        int start = body.indexOf("\"accessToken\":\"") + "\"accessToken\":\"".length();
        return body.substring(start, body.indexOf("\"", start));
    }
}
