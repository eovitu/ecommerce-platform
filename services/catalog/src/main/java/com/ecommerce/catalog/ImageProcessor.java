package com.ecommerce.catalog;

import com.ecommerce.platform.web.ApiException;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import java.awt.image.Raster;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Confere o arquivo enviado e regrava em JPEG, sem metadados, nas larguras da loja. */
@Component
class ImageProcessor {

    static final int MAX_BYTES = 5 * 1024 * 1024;
    static final List<Integer> WIDTHS = List.of(400, 800, 1600);
    private static final long MAX_PIXELS = 40_000_000;
    // Teto do que vai para a memória: o contêiner tem 512 MB.
    private static final double MAX_DECODED_PIXELS = 16_000_000;
    private static final Color BACKGROUND = new Color(0xE6E7E4);
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

    /** Uma imagem por vez: várias decodificações juntas não caberiam na memória. */
    synchronized Map<Integer, byte[]> resize(byte[] original) {
        if (original.length > MAX_BYTES) {
            throw tooLarge();
        }
        String format = startsWith(original, JPEG) ? "jpeg" : startsWith(original, PNG) ? "png" : null;
        if (format == null) {
            throw invalid();
        }
        int orientation = format.equals("jpeg") ? orientation(original) : 1;
        BufferedImage image = upright(decode(original, format, orientation), orientation);
        Map<Integer, byte[]> files = new LinkedHashMap<>();
        for (int width : WIDTHS) {
            files.put(width, jpeg(scale(image, Math.min(width, image.getWidth()))));
        }
        return files;
    }

    static ApiException tooLarge() {
        return new ApiException(HttpStatus.CONTENT_TOO_LARGE, "IMAGE_TOO_LARGE", "Imagem grande demais",
                "Envie uma imagem de até 5 MB e 40 megapixels.");
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "IMAGE_INVALID", "Imagem inválida",
                "Envie um arquivo JPEG ou PNG que abra normalmente.");
    }

    private static BufferedImage decode(byte[] original, String format, int orientation) {
        ImageReader reader = ImageIO.getImageReadersByFormatName(format).next();
        try (ImageInputStream input = new MemoryCacheImageInputStream(new ByteArrayInputStream(original))) {
            reader.setInput(input, true, true);
            int width = reader.getWidth(0);
            int height = reader.getHeight(0);
            long pixels = (long) width * height;
            if (pixels > MAX_PIXELS) {
                throw tooLarge();
            }
            // Um JPEG cortado não lança erro, só avisa.
            List<String> warnings = new ArrayList<>();
            reader.addIIOReadWarningListener((source, warning) -> warnings.add(warning));
            ImageReadParam param = reader.getDefaultReadParam();
            int shownWidth = orientation >= 5 ? height : width;
            int step = Math.max(1, Math.max(shownWidth / WIDTHS.getLast(),
                    (int) Math.ceil(Math.sqrt(pixels / MAX_DECODED_PIXELS))));
            param.setSourceSubsampling(step, step, 0, 0);
            BufferedImage image = reader.read(0, param);
            if (warnings.stream().anyMatch(warning -> warning.contains("Premature end")
                    || warning.contains("Truncated"))) {
                throw invalid();
            }
            return image;
        } catch (ApiException exception) {
            throw exception;
        } catch (IOException | RuntimeException exception) {
            throw invalid();
        } finally {
            reader.dispose();
        }
    }

    /** Desenha sobre o fundo da loja já na posição indicada pelo EXIF. */
    private static BufferedImage upright(BufferedImage source, int orientation) {
        BufferedImage image = grayToRgb(source);
        int width = image.getWidth();
        int height = image.getHeight();
        AffineTransform transform = switch (orientation) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, width, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, width, height);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, height);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, height, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, height, width);
            case 8 -> new AffineTransform(0, -1, 1, 0, 0, width);
            default -> new AffineTransform();
        };
        boolean sideways = orientation >= 5;
        BufferedImage result = new BufferedImage(sideways ? height : width, sideways ? width : height,
                BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = result.createGraphics();
        graphics.setColor(BACKGROUND);
        graphics.fillRect(0, 0, result.getWidth(), result.getHeight());
        graphics.drawImage(image, transform, null);
        graphics.dispose();
        return result;
    }

    /** O Java trata cinza como luz linear e clarearia a foto ao desenhar, então os tons são copiados. */
    private static BufferedImage grayToRgb(BufferedImage image) {
        if (image.getColorModel() instanceof IndexColorModel
                || image.getColorModel().getNumColorComponents() != 1) {
            return image;
        }
        Raster raster = image.getRaster();
        int max = (1 << raster.getSampleModel().getSampleSize(0)) - 1;
        boolean alpha = raster.getNumBands() > 1;
        BufferedImage result = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int gray = raster.getSample(x, y, 0) * 255 / max;
                int opacity = alpha ? raster.getSample(x, y, 1) * 255 / max : 255;
                result.setRGB(x, y, opacity << 24 | gray << 16 | gray << 8 | gray);
            }
        }
        return result;
    }

    /** Reduz pela metade até chegar perto, para não serrilhar. */
    private static BufferedImage scale(BufferedImage source, int width) {
        int height = Math.max(1, (int) Math.round((double) source.getHeight() * width / source.getWidth()));
        BufferedImage image = source;
        while (image.getWidth() / 2 > width) {
            image = draw(image, image.getWidth() / 2, Math.max(1, image.getHeight() / 2));
        }
        return image.getWidth() == width ? image : draw(image, width, height);
    }

    private static BufferedImage draw(BufferedImage source, int width, int height) {
        BufferedImage result = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = result.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        graphics.drawImage(source, 0, 0, width, height, null);
        graphics.dispose();
        return result;
    }

    private static byte[] jpeg(BufferedImage image) {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (var output = new MemoryCacheImageOutputStream(bytes)) {
            writer.setOutput(output);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(0.85f);
            writer.write(null, new IIOImage(image, null, null), param);
        } catch (IOException exception) {
            throw new IllegalStateException("Falha ao gravar JPEG", exception);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }

    /** Lê só a orientação do bloco EXIF. Qualquer coisa fora do comum vale como "normal". */
    private static int orientation(byte[] jpeg) {
        try {
            ByteBuffer data = ByteBuffer.wrap(jpeg);
            int position = 2;
            while ((data.get(position) & 0xFF) == 0xFF) {
                int marker = data.get(position + 1) & 0xFF;
                int length = data.getShort(position + 2) & 0xFFFF;
                if (marker == 0xDA) {
                    break;
                }
                if (marker == 0xE1 && data.getInt(position + 4) == 0x45786966) {
                    int tiff = position + 10;
                    ByteBuffer exif = data.duplicate()
                            .order(data.get(tiff) == 'I' ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
                    int directory = tiff + exif.getInt(tiff + 4);
                    int entries = exif.getShort(directory) & 0xFFFF;
                    for (int i = 0; i < entries; i++) {
                        int entry = directory + 2 + i * 12;
                        if ((exif.getShort(entry) & 0xFFFF) == 0x0112) {
                            int value = exif.getShort(entry + 8) & 0xFFFF;
                            return value >= 1 && value <= 8 ? value : 1;
                        }
                    }
                    break;
                }
                position += 2 + length;
            }
        } catch (IndexOutOfBoundsException malformed) {
            return 1;
        }
        return 1;
    }

    private static boolean startsWith(byte[] bytes, byte[] prefix) {
        return bytes.length >= prefix.length && Arrays.equals(bytes, 0, prefix.length, prefix, 0, prefix.length);
    }
}
