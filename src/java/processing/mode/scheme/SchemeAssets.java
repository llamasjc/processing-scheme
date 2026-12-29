package processing.mode.scheme;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * PNG copies of a sketch's JPEG, GIF and BMP images. mewnala only reads PNG,
 * so load-image looks for photo.jpg.png when it's asked for photo.jpg.
 */
final class SchemeAssets {
  private SchemeAssets() {}

  static void convertImages(Path assets) throws IOException {
    if (!Files.isDirectory(assets)) return;
    List<Path> images;
    try (var walk = Files.walk(assets)) {
      images = walk.filter(f -> Files.isRegularFile(f)
        && f.getFileName().toString().toLowerCase().matches(".*\\.(jpe?g|gif|bmp)")).toList();
    }
    ImageIO.setUseCache(false);
    for (Path src : images) {
      Path png = src.resolveSibling(src.getFileName() + ".png");
      if (Files.exists(png) && Files.getLastModifiedTime(png).compareTo(Files.getLastModifiedTime(src)) >= 0) continue;
      try {
        BufferedImage img = ImageIO.read(src.toFile());
        if (img != null) {
          BufferedImage rgba = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_ARGB);
          rgba.createGraphics().drawImage(img, 0, 0, null);
          ImageIO.write(rgba, "png", png.toFile());
          continue;
        }
      } catch (IOException | RuntimeException e) { /* reported below */ }
      System.err.println("[SchemeMode] could not read " + src.getFileName());
    }
  }
}
