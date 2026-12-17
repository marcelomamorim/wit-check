package foo;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertThrows;
class ScaleTest {
    @Test void negative() {
        assertThrows(IllegalArgumentException.class, () -> Scale.apply(-1));
    }
}
