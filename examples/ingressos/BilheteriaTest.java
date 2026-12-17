package demo;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BilheteriaTest {
    @Test void recusaZero() {
        assertThrows(IllegalArgumentException.class, () -> Bilheteria.total(0));
    }
    @Test void aceitaSeis() {
        assertEquals(120, Bilheteria.total(6));
    }
}
