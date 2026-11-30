package ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.DomainException;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Value Object: RatingChange")
class RatingChangeTest {

    @Test
    @DisplayName("GIVEN deltaRR and tierStatus THEN rating change is created")
    void validRating() {
        var rating = new RatingChange(25, "PROMOTED");
        assertEquals(25, rating.deltaRR());
        assertEquals("PROMOTED", rating.tierStatus());
    }

    @Test
    @DisplayName("GIVEN negative deltaRR THEN still valid (a loss lowers rating)")
    void negativeDeltaIsValid() {
        assertDoesNotThrow(() -> new RatingChange(-18, "DEMOTE"));
    }

    @Test
    @DisplayName("GIVEN null tierStatus THEN INVALID_RATING")
    void nullTier() {
        var ex = assertThrows(DomainException.class, () -> new RatingChange(10, null));
        assertEquals("INVALID_RATING", ex.getCode());
    }

    @Test
    @DisplayName("GIVEN blank tierStatus THEN INVALID_RATING")
    void blankTier() {
        var ex = assertThrows(DomainException.class, () -> new RatingChange(10, "   "));
        assertEquals("INVALID_RATING", ex.getCode());
    }
}
