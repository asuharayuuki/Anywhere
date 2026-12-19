# Shizuku starts this class by name in its own process.
-keep class app.anywhere.core.backend.PrivilegedService { <init>(); *; }
-keep class app.anywhere.IPrivilegedService { *; }
-keep class app.anywhere.IPrivilegedService$* { *; }
