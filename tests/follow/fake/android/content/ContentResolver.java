package android.content;

import android.database.Cursor;
import android.net.Uri;

import java.lang.reflect.Proxy;

/** Stands in for the question to the Orders app: one row with its hours, when they were written, and the format. */
public class ContentResolver {
    public String data;
    public long at;
    /** How Orders answers: "row", "empty" (no row), "null" (no cursor), "throw". */
    public String mode = "row";
    public int asks;
    public int closed;

    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        asks++;
        if ("throw".equals(mode)) {
            throw new SecurityException("not allowed");
        }
        if ("null".equals(mode)) {
            return null;
        }
        final boolean row = "row".equals(mode);
        final String rowData = data;
        final long rowAt = at;
        return (Cursor) Proxy.newProxyInstance(Cursor.class.getClassLoader(), new Class<?>[]{Cursor.class}, (proxy, method, a) -> {
            switch (method.getName()) {
                case "moveToFirst":
                    return row;
                case "getColumnIndexOrThrow":
                    if ("data".equals(a[0])) {
                        return 0;
                    }
                    if ("at".equals(a[0])) {
                        return 1;
                    }
                    throw new IllegalArgumentException("no column " + a[0]);
                case "getString":
                    return rowData;
                case "getLong":
                    return rowAt;
                case "close":
                    closed++;
                    return null;
                default:
                    throw new UnsupportedOperationException(method.getName());
            }
        });
    }
}
