package foo;
public class Scale {
    public static int apply(int x) {
        if (x < 0) throw new IllegalArgumentException("negative");
        if (x > 10) throw new IllegalStateException("too high");
        return x;
    }
}
