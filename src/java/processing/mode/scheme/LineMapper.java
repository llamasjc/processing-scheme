package processing.mode.scheme;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * LineMapper — maps Python traceback line numbers → original .scm line numbers.
 *
 * The Transpiler emits "# scm:N" comments before every statement.
 * We scan those to build the mapping table.
 */
public class LineMapper {

    private static final Pattern MARKER   = Pattern.compile("^\\s*#\\s*scm:(\\d+)\\s*$");
    private static final Pattern TB_FILE  = Pattern.compile("File \"(.+?)\", line (\\d+)");
    private static final Pattern ERR_LINE = Pattern.compile("^(.+Error|Exception):\\s*(.*)$");

    // what the program itself prints: "Error on line 12: ..." or "Error on line 3 of Ball.scm: ..."
    private static final Pattern REPORTED = Pattern.compile("^Error on line (\\d+)(?: of (.+?))?: (.*)$");

    private final SchemeTabs tabs;
    private final java.util.List<Integer> tabIndex;
    private final int[] pyToScm;
    private final int   pyLineCount;

    /** @param tabIndex the editor's tab number for each of tabs */
    LineMapper(String generatedPython, SchemeTabs tabs, java.util.List<Integer> tabIndex) {
        this.tabs = tabs; this.tabIndex = tabIndex;
        String[] lines = generatedPython.split("\n", -1);
        pyLineCount = lines.length;
        pyToScm = new int[pyLineCount + 1];
        int cur = -1;
        for (int i = 0; i < lines.length; i++) {
            Matcher m = MARKER.matcher(lines[i]);
            if (m.matches()) cur = Integer.parseInt(m.group(1));
            pyToScm[i + 1] = cur;
        }
    }

    public int toSchemeLine(int pyLine) {
        if (pyLine < 1 || pyLine > pyLineCount) return -1;
        return pyToScm[pyLine];
    }

    public SchemeError parseTraceback(String stderr, String sketchFile) {
        String[] lines = stderr.split("\n");
        // the first report is the innermost one
        for (String line : lines) {
            Matcher m = REPORTED.matcher(line);
            if (!m.matches()) continue;
            int tab = m.group(2) == null ? 0 : Math.max(0, tabs.names.indexOf(m.group(2)));
            return new SchemeError(m.group(3), Integer.parseInt(m.group(1)), tabs.names.get(tab), tabIndex.get(tab));
        }
        int lastPyLine = -1;
        String errorType = null, errorMsg = null;
        for (String line : lines) {
            Matcher m = TB_FILE.matcher(line);
            if (m.find()) {
                String file = m.group(1);
                // Use any .py frame - the last one in the sketch is what we want
                if (file.endsWith(".py")) {
                    try { lastPyLine = Integer.parseInt(m.group(2)); } catch (NumberFormatException ignored) {}
                }
            }
            Matcher em = ERR_LINE.matcher(line.trim());
            if (em.matches()) { errorType = em.group(1); errorMsg = em.group(2).trim(); }
        }
        int scmLine = lastPyLine >= 0 ? toSchemeLine(lastPyLine) : -1;
        if (errorMsg == null) {
            for (int i = lines.length - 1; i >= 0; i--) {
                if (!lines[i].isBlank()) { errorMsg = lines[i].trim(); break; }
            }
        }
        String msg = errorType != null ? errorType + ": " + errorMsg : (errorMsg != null ? errorMsg : "Python error");
        SchemeTabs.Place at = tabs.locate(scmLine);
        return new SchemeError(msg, at.line(), sketchFile, tabIndex.get(at.tab()));
    }
}

