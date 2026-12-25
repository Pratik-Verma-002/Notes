package app.notes.secret.cwp.nativeengine;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** Java -> Kotlin bridge -> Rust. */
public class NativeEngineJavaTest {
    @Rule public final TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void javaCanCallTheEngine() throws Exception {
        File input = tmp.newFile();
        Files.write(input.toPath(), "abc".getBytes(StandardCharsets.UTF_8));
        try (NativeEngineJava engine = new NativeEngineJava(tmp.newFolder(), true)) {
            assertEquals(
                    "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                    engine.sha256(input).get(30, TimeUnit.SECONDS));
        }
    }
}
