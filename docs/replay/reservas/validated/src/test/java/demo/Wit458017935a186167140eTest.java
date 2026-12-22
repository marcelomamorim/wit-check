package demo;
import org.junit.Test;
import static org.junit.Assert.assertThrows;
public class Wit458017935a186167140eTest {
  @Test public void zero() { Reserva reserva = new Reserva(); assertThrows(IllegalArgumentException.class, () -> reserva.confirmar(0, 5)); }
  @Test public void limite() { Reserva reserva = new Reserva(); assertThrows(IllegalArgumentException.class, () -> reserva.confirmar(5, 8)); }
  @Test public void disponibilidade() { Reserva reserva = new Reserva(); assertThrows(IllegalStateException.class, () -> reserva.confirmar(3, 2)); }
}