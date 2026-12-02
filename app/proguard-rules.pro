# Room & Twin Release ProGuard / R8 Rules
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**

# Preserve parcelables & serialized entries if added later
-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    private static final java.io.ObjectStreamField[] serialPersistentFields;
    !static !transient <fields>;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
    java.lang.Object writeReplace();
    java.lang.Object readResolve();
}

# Play Billing / Ads / Games rules (active when optional SDKs are enabled)
-keep class com.android.billingclient.api.** { *; }
-keep class com.google.android.gms.ads.** { *; }
-keep class com.google.android.gms.games.** { *; }
