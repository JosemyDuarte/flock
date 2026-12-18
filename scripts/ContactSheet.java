import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/**
 * Tiles PNGs into one contact sheet, each scaled by a factor and labelled with its file name.
 *
 *   java scripts/ContactSheet.java <out.png> <scale> <columns> <in.png>...
 *
 * At scale 0.25 a 2340 x 1080 screenshot is about what a 6.1" phone shows from 2 m.
 */
public class ContactSheet {
    public static void main(String[] args) throws Exception {
        File out = new File(args[0]);
        double scale = Double.parseDouble(args[1]);
        int columns = Integer.parseInt(args[2]);
        int count = args.length - 3;
        BufferedImage first = ImageIO.read(new File(args[3]));
        int w = (int) Math.round(first.getWidth() * scale);
        int h = (int) Math.round(first.getHeight() * scale);
        int label = 18;
        int gap = 6;
        int rows = (count + columns - 1) / columns;
        BufferedImage sheet = new BufferedImage(columns * (w + gap), rows * (h + label + gap), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = sheet.createGraphics();
        g.setColor(new Color(0x303030));
        g.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 13));
        for (int i = 0; i < count; i++) {
            File in = new File(args[i + 3]);
            int x = (i % columns) * (w + gap);
            int y = (i / columns) * (h + label + gap);
            g.drawImage(ImageIO.read(in), x, y + label, w, h, null);
            String name = in.getName().replaceAll("\\.png$", "");
            name = name.substring(name.lastIndexOf('.') + 1);
            g.setColor(Color.LIGHT_GRAY);
            g.drawString(name, x + 4, y + 14);
        }
        g.dispose();
        ImageIO.write(sheet, "png", out);
    }
}
