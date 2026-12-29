package processing.mode.scheme;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The tabs of a sketch as one program. Every line has a number in the whole
 * sketch (the tabs one after another), and locate() turns that number back
 * into a tab and a line of it, for errors.
 */
final class SchemeTabs {
  /** A 0-based tab and a 1-based line of it; the line is -1 when it isn't known. */
  record Place(int tab, int line) {}

  final List<String> names;
  final List<String> texts;
  /** Lines of the sketch before each tab. */
  final int[] starts;

  SchemeTabs(List<String> names, List<String> texts) {
    this.names = List.copyOf(names);
    this.texts = List.copyOf(texts);
    starts = new int[texts.size()];
    int line = 0;
    for (int i = 0; i < starts.length; i++) {
      starts[i] = line;
      line += this.texts.get(i).split("\n", -1).length;
    }
  }

  /**
   * A sketch file and, when it is its folder's main tab (Ball/Ball.scm), the
   * folder's other Scheme files too, in the order Processing shows them.
   */
  static SchemeTabs fromFile(Path main) throws IOException {
    List<Path> files = new ArrayList<>(List.of(main));
    Path dir = main.toAbsolutePath().normalize().getParent();
    String name = main.getFileName().toString();
    if (dir != null && dir.getFileName() != null
        && name.replaceAll("\\.(scm|sch)$", "").equals(dir.getFileName().toString())) {
      try (var ls = Files.list(dir)) {
        ls.filter(Files::isRegularFile)
          .filter(f -> isScheme(f.getFileName().toString()) && !f.getFileName().toString().equals(name))
          .sorted((a, b) -> a.getFileName().toString().compareToIgnoreCase(b.getFileName().toString()))
          .forEach(files::add);
      }
    }
    List<String> names = new ArrayList<>(), texts = new ArrayList<>();
    for (Path f : files) {
      names.add(f.getFileName().toString());
      texts.add(Files.readString(f));
    }
    return new SchemeTabs(names, texts);
  }

  static boolean isScheme(String fileName) {
    return fileName.matches("[^.].*\\.(scm|sch)");
  }

  Place locate(int line) {
    if (line < 1) return new Place(0, -1);
    int tab = 0;
    for (int i = 0; i < starts.length; i++) if (starts[i] < line) tab = i;
    return new Place(tab, line - starts[tab]);
  }

  /**
   * The sketch's forms, macros expanded, numbered by line of the whole sketch.
   * With several tabs, procedures and record types come first, so that a
   * variable in one tab can use what another tab defines; everything else
   * stays in order, the main tab first.
   */
  List<SExpr> parse() throws SchemeException {
    List<SExpr> all = new ArrayList<>();
    // each tab on its own: a form left open ends with its tab
    for (int i = 0; i < starts.length; i++) all.addAll(Parser.read("\n".repeat(starts[i]) + texts.get(i)));
    if (starts.length > 1) {
      List<SExpr> first = new ArrayList<>(), rest = new ArrayList<>();
      for (SExpr f : all) (isDefinitionOnly(f) ? first : rest).add(f);
      first.addAll(rest);
      all = first;
    }
    return Parser.prepare(all);
  }

  /** (define (f ...) ...), (define f (lambda ...)) and record types: evaluating them uses no variable. */
  private static boolean isDefinitionOnly(SExpr f) {
    if (f.isForm("define-record-type") || f.isForm("define-syntax")) return true;
    if (!f.isForm("define") || !(((SExpr.Pair) f).cdr() instanceof SExpr.Pair p)) return false;
    if (p.car() instanceof SExpr.Pair) return true;
    return p.cdr() instanceof SExpr.Pair value && value.car().isForm("lambda");
  }
}
