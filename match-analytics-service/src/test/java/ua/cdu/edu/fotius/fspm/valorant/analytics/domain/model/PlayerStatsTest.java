package ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.DomainException;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Value Object: PlayerStats")
class PlayerStatsTest {

    @Test
    @DisplayName("GIVEN non-negative values THEN stats are created")
    void validStats() {
        var stats = new PlayerStats(22, 12, 5, 310);
        assertEquals(22, stats.kills());
        assertEquals(12, stats.deaths());
        assertEquals(5, stats.assists());
        assertEquals(310, stats.combatScore());
    }

    @Test
    @DisplayName("GIVEN all zeros THEN stats are valid (boundary)")
    void zerosAreValid() {
        assertDoesNotThrow(() -> new PlayerStats(0, 0, 0, 0));
    }

    @Test
    @DisplayName("GIVEN negative kills THEN INVALID_STATS")
    void negativeKills() {
        var ex = assertThrows(DomainException.class, () -> new PlayerStats(-1, 0, 0, 0));
        assertEquals("INVALID_STATS", ex.getCode());
    }

    @Test
    @DisplayName("GIVEN negative deaths THEN INVALID_STATS")
    void negativeDeaths() {
        var ex = assertThrows(DomainException.class, () -> new PlayerStats(0, -1, 0, 0));
        assertEquals("INVALID_STATS", ex.getCode());
    }

    @Test
    @DisplayName("GIVEN negative assists THEN INVALID_STATS")
    void negativeAssists() {
        var ex = assertThrows(DomainException.class, () -> new PlayerStats(0, 0, -1, 0));
        assertEquals("INVALID_STATS", ex.getCode());
    }

    @Test
    @DisplayName("GIVEN negative combatScore THEN INVALID_STATS")
    void negativeCombatScore() {
        var ex = assertThrows(DomainException.class, () -> new PlayerStats(0, 0, 0, -1));
        assertEquals("INVALID_STATS", ex.getCode());
    }

    @Test
    @DisplayName("GIVEN two stats with same values THEN they are equal (Value Object)")
    void equalityByValue() {
        assertEquals(new PlayerStats(1, 2, 3, 4), new PlayerStats(1, 2, 3, 4));
    }
}
