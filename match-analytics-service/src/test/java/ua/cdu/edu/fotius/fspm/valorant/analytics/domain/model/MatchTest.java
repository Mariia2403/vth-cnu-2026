package ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.DomainException;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Entity: Match.record()")
class MatchTest {

    private static final PlayerStats STATS = new PlayerStats(22, 12, 5, 310);
    private static final RatingChange RATING = new RatingChange(25, "PROMOTED");

    @Test
    @DisplayName("GIVEN valid data THEN match is recorded with a generated id and trimmed map name")
    void validMatch() {
        var match = Match.record("r-101", "p-001", "  Ascent  ", true, 5, STATS, RATING);

        assertNotNull(match.getId());
        assertFalse(match.getId().isBlank());
        assertEquals("r-101", match.getRosterId());
        assertEquals("p-001", match.getPlayerId());
        assertEquals("Ascent", match.getMapName());
        assertEquals(5, match.getRoundMargin());
        assertSame(STATS, match.getStats());
        assertSame(RATING, match.getRatingChange());
    }

    @Test
    @DisplayName("GIVEN two recorded matches THEN their ids are different")
    void idsAreUnique() {
        var a = Match.record("r-101", "p-001", "Ascent", true, 5, STATS, RATING);
        var b = Match.record("r-101", "p-001", "Ascent", true, 5, STATS, RATING);
        assertNotEquals(a.getId(), b.getId());
    }

    @Test
    @DisplayName("GIVEN win THEN result() is WIN")
    void resultWin() {
        assertEquals("WIN", Match.record("r-101", "p-001", "Ascent", true, 5, STATS, RATING).result());
    }

    @Test
    @DisplayName("GIVEN loss THEN result() is LOSS")
    void resultLoss() {
        assertEquals("LOSS", Match.record("r-101", "p-001", "Ascent", false, 3, STATS, RATING).result());
    }

    @Test
    @DisplayName("GIVEN roundMargin = 0 THEN match is valid (boundary)")
    void zeroRoundMargin() {
        assertDoesNotThrow(() -> Match.record("r-101", "p-001", "Ascent", true, 0, STATS, RATING));
    }

    @Test
    @DisplayName("GIVEN negative roundMargin THEN INVALID_MATCH")
    void negativeRoundMargin() {
        var ex = assertThrows(DomainException.class,
            () -> Match.record("r-101", "p-001", "Ascent", true, -1, STATS, RATING));
        assertEquals("INVALID_MATCH", ex.getCode());
    }

    @Test
    @DisplayName("GIVEN blank rosterId THEN INVALID_MATCH mentioning rosterId")
    void blankRosterId() {
        var ex = assertThrows(DomainException.class,
            () -> Match.record(" ", "p-001", "Ascent", true, 5, STATS, RATING));
        assertEquals("INVALID_MATCH", ex.getCode());
        assertTrue(ex.getMessage().contains("rosterId"));
    }

    @Test
    @DisplayName("GIVEN null playerId THEN INVALID_MATCH mentioning playerId")
    void nullPlayerId() {
        var ex = assertThrows(DomainException.class,
            () -> Match.record("r-101", null, "Ascent", true, 5, STATS, RATING));
        assertEquals("INVALID_MATCH", ex.getCode());
        assertTrue(ex.getMessage().contains("playerId"));
    }

    @Test
    @DisplayName("GIVEN empty mapName THEN INVALID_MATCH mentioning mapName")
    void emptyMapName() {
        var ex = assertThrows(DomainException.class,
            () -> Match.record("r-101", "p-001", "", true, 5, STATS, RATING));
        assertEquals("INVALID_MATCH", ex.getCode());
        assertTrue(ex.getMessage().contains("mapName"));
    }

    @Test
    @DisplayName("GIVEN null stats THEN INVALID_MATCH")
    void nullStats() {
        var ex = assertThrows(DomainException.class,
            () -> Match.record("r-101", "p-001", "Ascent", true, 5, null, RATING));
        assertEquals("INVALID_MATCH", ex.getCode());
    }

    @Test
    @DisplayName("GIVEN null ratingChange THEN INVALID_MATCH")
    void nullRating() {
        var ex = assertThrows(DomainException.class,
            () -> Match.record("r-101", "p-001", "Ascent", true, 5, STATS, null));
        assertEquals("INVALID_MATCH", ex.getCode());
    }
}
