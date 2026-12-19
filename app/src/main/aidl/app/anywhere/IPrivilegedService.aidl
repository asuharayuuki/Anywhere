package app.anywhere;

import android.os.Bundle;
import android.os.ParcelFileDescriptor;

// Runs in the Shizuku user service process (uid 2000, or 0 if Shizuku runs as root).
interface IPrivilegedService {
    // Transaction code reserved by Shizuku for destroying the service.
    void destroy() = 16777114;

    int uid() = 1;

    // Runs `sh -c script`. The bundle holds "code" (int), "out" and "err" (String).
    Bundle exec(String script) = 2;

    // Copies src to path. Only paths inside /data/local/tmp/xray/ are accepted.
    boolean writeFile(String path, in ParcelFileDescriptor src) = 3;
}
