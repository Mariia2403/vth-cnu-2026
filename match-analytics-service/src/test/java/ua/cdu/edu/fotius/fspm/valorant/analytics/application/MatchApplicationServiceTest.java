package ua.cdu.edu.fotius.fspm.valorant.analytics.application;

import io.micronaut.http.HttpStatus;
import io.micronaut.http.client.exceptions.HttpClientResponseException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import ua.cdu.edu.fotius.fspm.valorant.analytics.application.MatchApplicationService.SubmitMatchCommand;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.DomainException;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.Match;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchHistoryEntry;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.repository.MatchRepository;
import ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.client.RankCalculatorClient;
import ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.client.RosterServiceClient;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Pure unit tests of the submit-match use case: no Micronaut context, no database, no network.
 * The three ports (MatchRepository, RankCalculatorClient, RosterServiceClient) are Mockito mocks,
 * so every branch of MatchApplicationService can be driven in milliseconds.
 */
@DisplayName("Use case: MatchApplicationService")
class MatchApplicationServiceTest {

    private static final String ROSTER_ID = "r-101";
    private static final String AUTH = "Bearer jwt-token-for-ProGamer#EUW";

    private MatchRepository matchRepository;
    private RankCalculatorClient rankClient;
    private RosterServiceClient rosterClient;
    private MatchApplicationService service;

    @BeforeEach
    void setUp() {
        matchRepository = mock(MatchRepository.class);
        rankClient = mock(RankCalculatorClient.class);
        rosterClient = mock(RosterServiceClient.class);
        // Constructor injection by hand: this is exactly what DI lets us do in tests
        service = new MatchApplicationService(matchRepository, rankClient, rosterClient);
    }

    // ---------- happy path ----------

    @Test
    @DisplayName("GIVEN LOCKED roster WHEN submitting THEN rank -> archive -> save, in this order")
    void lockedRosterIsRecorded() {
        rosterHasStatus("LOCKED");
        when(rankClient.calculateRating(any()))
            .thenReturn(new RankCalculatorClient.RankCalculationResponse(25, "PROMOTED"));

        Match match = service.submitMatch(command(22), AUTH);

        assertEquals(ROSTER_ID, match.getRosterId());
        assertEquals("WIN", match.result());
        assertEquals(25, match.getRatingChange().deltaRR());
        assertEquals("PROMOTED", match.getRatingChange().tierStatus());

        InOrder order = inOrder(rosterClient, rankClient, matchRepository);
        order.verify(rosterClient).getRoster(ROSTER_ID, AUTH);
        order.verify(rankClient).calculateRating(any());
        order.verify(rosterClient).archiveRoster(ROSTER_ID, AUTH);
        order.verify(matchRepository).save(match);
        verify(rosterClient, never()).unarchiveRoster(anyString(), anyString());
    }

    @Test
    @DisplayName("GIVEN a command WHEN submitting THEN its stats are passed to Rank Calculator unchanged")
    void statsArePassedToRankCalculator() {
        rosterHasStatus("LOCKED");
        when(rankClient.calculateRating(any()))
            .thenReturn(new RankCalculatorClient.RankCalculationResponse(10, "MAINTAINED"));

        service.submitMatch(command(22), AUTH);

        ArgumentCaptor<RankCalculatorClient.RankCalculationRequest> sent =
            ArgumentCaptor.forClass(RankCalculatorClient.RankCalculationRequest.class);
        verify(rankClient).calculateRating(sent.capture());
        assertTrue(sent.getValue().isWin());
        assertEquals(5, sent.getValue().roundMargin());
        assertEquals(22, sent.getValue().kills());
        assertEquals(12, sent.getValue().deaths());
        assertEquals(310, sent.getValue().combatScore());
    }

    // ---------- fail-fast validation ----------

    @Test
    @DisplayName("GIVEN negative kills WHEN submitting THEN INVALID_STATS before any call to other services")
    void invalidStatsFailFast() {
        var ex = assertThrows(DomainException.class, () -> service.submitMatch(command(-1), AUTH));

        assertEquals("INVALID_STATS", ex.getCode());
        verifyNoInteractions(rosterClient, rankClient, matchRepository);
    }

    // ---------- roster status ----------

    @Test
    @DisplayName("GIVEN ARCHIVED roster WHEN submitting THEN MATCH_ALREADY_SUBMITTED and nothing else happens")
    void archivedRoster() {
        rosterHasStatus("ARCHIVED");

        var ex = assertThrows(DomainException.class, () -> service.submitMatch(command(22), AUTH));

        assertEquals("MATCH_ALREADY_SUBMITTED", ex.getCode());
        verifyNoInteractions(rankClient, matchRepository);
        verify(rosterClient, never()).archiveRoster(anyString(), anyString());
    }

    @Test
    @DisplayName("GIVEN DRAFT roster WHEN submitting THEN ROSTER_NOT_LOCKED")
    void draftRoster() {
        rosterHasStatus("DRAFT");

        var ex = assertThrows(DomainException.class, () -> service.submitMatch(command(22), AUTH));

        assertEquals("ROSTER_NOT_LOCKED", ex.getCode());
        verifyNoInteractions(rankClient, matchRepository);
    }

    @Test
    @DisplayName("GIVEN roster-service answers 404 WHEN submitting THEN ROSTER_NOT_FOUND")
    void rosterNotFound() {
        doThrow(httpError(HttpStatus.NOT_FOUND)).when(rosterClient).getRoster(ROSTER_ID, AUTH);

        var ex = assertThrows(DomainException.class, () -> service.submitMatch(command(22), AUTH));

        assertEquals("ROSTER_NOT_FOUND", ex.getCode());
        verifyNoInteractions(rankClient, matchRepository);
    }

    @Test
    @DisplayName("GIVEN roster-service answers 500 WHEN submitting THEN ROSTER_UNAVAILABLE")
    void rosterUnavailable() {
        doThrow(httpError(HttpStatus.INTERNAL_SERVER_ERROR)).when(rosterClient).getRoster(ROSTER_ID, AUTH);

        var ex = assertThrows(DomainException.class, () -> service.submitMatch(command(22), AUTH));

        assertEquals("ROSTER_UNAVAILABLE", ex.getCode());
    }

    // ---------- archive + Saga compensation ----------

    @Test
    @DisplayName("GIVEN archive answers 409 (parallel submit won) WHEN submitting THEN MATCH_ALREADY_SUBMITTED and no save")
    void archiveConflict() {
        rosterHasStatus("LOCKED");
        when(rankClient.calculateRating(any()))
            .thenReturn(new RankCalculatorClient.RankCalculationResponse(25, "PROMOTED"));
        doThrow(httpError(HttpStatus.CONFLICT)).when(rosterClient).archiveRoster(ROSTER_ID, AUTH);

        var ex = assertThrows(DomainException.class, () -> service.submitMatch(command(22), AUTH));

        assertEquals("MATCH_ALREADY_SUBMITTED", ex.getCode());
        verify(matchRepository, never()).save(any());
    }

    @Test
    @DisplayName("GIVEN DB save fails WHEN submitting THEN roster is unarchived (compensation) and PERSISTENCE_FAILED")
    void saveFailureIsCompensated() {
        rosterHasStatus("LOCKED");
        when(rankClient.calculateRating(any()))
            .thenReturn(new RankCalculatorClient.RankCalculationResponse(25, "PROMOTED"));
        doThrow(new RuntimeException("connection lost")).when(matchRepository).save(any());

        var ex = assertThrows(DomainException.class, () -> service.submitMatch(command(22), AUTH));

        assertEquals("PERSISTENCE_FAILED", ex.getCode());
        verify(rosterClient).archiveRoster(ROSTER_ID, AUTH);
        verify(rosterClient).unarchiveRoster(ROSTER_ID, AUTH);
    }

    @Test
    @DisplayName("GIVEN compensation itself fails WHEN DB save fails THEN still PERSISTENCE_FAILED (no crash)")
    void compensationFailureDoesNotHideOriginalError() {
        rosterHasStatus("LOCKED");
        when(rankClient.calculateRating(any()))
            .thenReturn(new RankCalculatorClient.RankCalculationResponse(25, "PROMOTED"));
        doThrow(new RuntimeException("connection lost")).when(matchRepository).save(any());
        doThrow(new RuntimeException("roster down")).when(rosterClient).unarchiveRoster(ROSTER_ID, AUTH);

        var ex = assertThrows(DomainException.class, () -> service.submitMatch(command(22), AUTH));

        assertEquals("PERSISTENCE_FAILED", ex.getCode());
    }

    // ---------- history ----------

    @Test
    @DisplayName("GIVEN player history in repository WHEN getHistory THEN it is returned as is")
    void historyDelegatesToRepository() {
        var entries = List.of(new MatchHistoryEntry("m-1", "Ascent", "WIN", 25, "PROMOTED"));
        when(matchRepository.findHistoryByPlayerId("p-001")).thenReturn(entries);

        assertEquals(entries, service.getHistory("p-001"));
    }

    // ---------- helpers ----------

    private SubmitMatchCommand command(int kills) {
        return new SubmitMatchCommand(ROSTER_ID, "p-001", "Ascent", true, 5, kills, 12, 5, 310, false);
    }

    private void rosterHasStatus(String status) {
        when(rosterClient.getRoster(ROSTER_ID, AUTH))
            .thenReturn(new RosterServiceClient.RosterResponse(ROSTER_ID, "p-001", "Ascent", status, null, null));
    }

    // An HTTP error from another service, as the Micronaut declarative client would throw it
    private HttpClientResponseException httpError(HttpStatus status) {
        HttpClientResponseException ex = mock(HttpClientResponseException.class);
        when(ex.getStatus()).thenReturn(status);
        when(ex.getMessage()).thenReturn(status.getReason());
        return ex;
    }
}
