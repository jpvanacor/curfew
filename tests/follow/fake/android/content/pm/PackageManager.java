package android.content.pm;

/** Stands in for the list of installed apps: which app, if any, owns the Orders hours. */
public class PackageManager {
    /** Null: no app answers for that authority (Orders is not installed). */
    public String providerOwner;

    public ProviderInfo resolveContentProvider(String authority, int flags) {
        if (providerOwner == null) {
            return null;
        }
        ProviderInfo info = new ProviderInfo();
        info.packageName = providerOwner;
        info.authority = authority;
        return info;
    }
}
