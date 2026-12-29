package processing.mode.scheme;

import processing.app.*;
import java.io.*;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;

public class SchemeBuild {
    private final Sketch     sketch;
    private final SchemeMode mode;
    public PreparedLaunch launch;
    public LineMapper     lineMapper;
    /** What's wrong with the sketch, when prepare() found an error in its code. */
    public SchemeError    error;

    public SchemeBuild(Sketch sketch, SchemeMode mode) {
        this.sketch = sketch; this.mode = mode;
    }

    public boolean prepare(RunnerListener listener) {
        if (!sketch.isReadOnly()) {
            try { sketch.save(); } catch (IOException e) {
                listener.statusError("Cannot save: " + e.getMessage()); return false;
            }
        }

        File primary = primaryFile();
        if (primary == null || !primary.exists()) {
            listener.statusError("No .scm file found."); return false;
        }

        // every tab, in the order the editor shows them
        SchemeTabs tabs;
        List<Integer> tabIndex = new ArrayList<>();
        try {
            List<String> names = new ArrayList<>(), texts = new ArrayList<>();
            for (int i = 0; i < sketch.getCodeCount(); i++) {
                File f = sketch.getCode(i).getFile();
                if (!SchemeTabs.isScheme(f.getName())) continue;
                names.add(f.getName());
                texts.add(Files.readString(f.toPath()));
                tabIndex.add(i);
            }
            tabs = new SchemeTabs(names, texts);
        } catch (IOException e) {
            listener.statusError("Cannot read sketch: " + e.getMessage()); return false;
        }

        String py;
        try { py = SchemeCli.toPython(tabs, sketch.getName()); } catch (SchemeException e) {
            SchemeTabs.Place at = tabs.locate(e.line);
            error = new SchemeError(SchemeLinter.friendly(e.getMessage()), at.line(),
                                    tabs.names.get(at.tab()), tabIndex.get(at.tab()));
            listener.statusError(error.toString()); return false;
        }
        lineMapper = new LineMapper(py, tabs, tabIndex);

        File buildDir = new File(sketch.getFolder(), "build");
        buildDir.mkdirs();
        File pyFile = new File(buildDir, sketch.getName() + ".py");
        try { Files.writeString(pyFile.toPath(), py); } catch (IOException e) {
            listener.statusError("Cannot write Python: " + e.getMessage()); return false;
        }

        launch = new PreparedLaunch(pyFile, primary.getName(),
                                    mode.getPythonExecutable(), sketch.getName());
        return true;
    }

    private File primaryFile() {
        for (SketchCode c : sketch.getCode())
            if (SchemeTabs.isScheme(c.getFile().getName())) return c.getFile();
        return null;
    }

    public static class PreparedLaunch {
        public final File pythonScript;
        public final String sketchFileName, pythonExe, sketchName;
        PreparedLaunch(File s, String sfn, String exe, String name) {
            pythonScript = s; sketchFileName = sfn; pythonExe = exe; sketchName = name;
        }
    }
}
