package com.sgmwstarlight.starrange;

import android.content.Context;
import android.util.AtomicFile;
import android.util.Log;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * Only aggregate statistics, in the application's private data directory. The
 * current trip and its curve live in a second file, so an older version can still
 * read trips.bin.
 */
final class TripStore {
    private interface Body { void write(DataOutputStream out) throws IOException; }
    private final AtomicFile file, journeys;
    TripStore(Context c) {
        file = new AtomicFile(new File(c.getFilesDir(), "trips.bin"));
        journeys = new AtomicFile(new File(c.getFilesDir(), "journey.bin"));
    }

    RangeModel load() {
        try (DataInputStream input = new DataInputStream(file.openRead())) {
            return RangeModel.read(input);
        } catch (FileNotFoundException first) {
            return new RangeModel();
        } catch (IOException e) {
            Log.w("StarRange", "Cannot restore local statistics", e);
            return new RangeModel();
        }
    }

    Journey loadJourney() {
        try (DataInputStream input = new DataInputStream(new BufferedInputStream(journeys.openRead()))) {
            return Journey.read(input);
        } catch (FileNotFoundException first) {
            return new Journey();
        } catch (IOException e) {
            Log.w("StarRange", "Cannot restore the current trip", e);
            return new Journey();
        }
    }

    void save(RangeModel m, Journey j) {
        if (m == null || m.lastTime == 0) return;
        write(file, m::write);
        write(journeys, j::write);
    }

    private static void write(AtomicFile target, Body body) {
        FileOutputStream stream = null;
        try {
            stream = target.startWrite();
            DataOutputStream out = new DataOutputStream(new BufferedOutputStream(stream));
            body.write(out);
            out.flush();
            target.finishWrite(stream);
        } catch (IOException e) {
            if (stream != null) target.failWrite(stream);
            Log.w("StarRange", "Cannot save local statistics", e);
        }
    }
}
