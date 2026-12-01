package android.net;

public abstract class Uri {
    public static Uri parse(String text) {
        final String kept = text;
        return new Uri() {
            @Override
            public String toString() {
                return kept;
            }
        };
    }
}
