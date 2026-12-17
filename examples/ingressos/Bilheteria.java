package demo;

public class Bilheteria {
    public static int total(int quantidade) {
        if (quantidade <= 0) {
            throw new IllegalArgumentException("Quantidade deve ser positiva");
        }
        return quantidade * 20;
    }
}
