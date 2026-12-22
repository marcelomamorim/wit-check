package demo;

import org.junit.Test;
import static org.junit.Assert.assertThrows;

public class Wit458017935a186167140eTest {
    @Test
    public void rejeitaMaisDeQuatroVagas() {
        Reserva reserva = new Reserva();
        assertThrows(IllegalArgumentException.class, () -> reserva.confirmar(5, 8));
    }

    @Test
    public void rejeitaQuandoNaoHaVagasSuficientes() {
        Reserva reserva = new Reserva();
        assertThrows(IllegalStateException.class, () -> reserva.confirmar(3, 2));
    }
}