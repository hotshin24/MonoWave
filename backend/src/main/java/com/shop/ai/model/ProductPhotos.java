package com.shop.ai.model;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/**
 * 실제 AI 업체에 보내도 되는 사진: 미리 골라 둔 상품 사진뿐이다. 올린 사진은 어느 상품 사진인지 알아보는 데만 쓰고, 업체에는 골라 둔 파일을 그대로 보낸다.
 * 잘못 알아봐도 나가는 것은 상품 사진이다. 비용의 문도 같은 폴더의 파일과 한 바이트까지 같은 사진만 넘긴다
 */
public final class ProductPhotos {

    /** 올린 사진은 브라우저가 줄이고 다시 압축해 바이트가 같지 않다. 32×32로 줄여 색의 차이를 본다. 같은 사진의 차이는 재 보니 2보다 작았다(300장) */
    private static final int SIDE = 32;
    private static final double SAME = 2.5, SHAPE = 0.03;

    private record Photo(AiImage image, int[] look) {}

    private final List<Photo> photos;

    private ProductPhotos(List<Photo> photos) { this.photos = photos; }

    /** @param folder JPEG(.jpg)만 든 폴더. 비었으면 보낼 수 있는 사진이 없다. 읽지 못하는 파일이 있으면 서버가 뜨지 않는다 */
    public static ProductPhotos of(String folder) {
        if (folder == null || folder.isBlank()) return new ProductPhotos(List.of());
        try (Stream<Path> files = Files.list(Path.of(folder))) {
            return new ProductPhotos(files.filter(f -> f.getFileName().toString().endsWith(".jpg") && !f.getFileName().toString().startsWith(".")).sorted().map(ProductPhotos::read).toList());
        } catch (IOException e) {
            throw new UncheckedIOException("상품 사진 폴더를 읽지 못함", e);
        }
    }

    public boolean isEmpty() { return photos.isEmpty(); }

    /** 올린 사진과 같은 상품 사진. 없으면 null */
    public AiImage same(AiImage sent) {
        int[] look;
        try {
            look = look(sent.jpeg());
        } catch (IOException e) {
            return null;
        }
        Photo best = null;
        double least = SAME;
        for (Photo p : photos) {
            double shape = (double) p.image.width() / p.image.height() / ((double) sent.width() / sent.height());
            if (Math.abs(shape - 1) > SHAPE) continue;
            long sum = 0;
            for (int i = 0; i < look.length; i++) sum += Math.abs(look[i] - p.look[i]);
            double d = (double) sum / look.length;
            if (d < least) {
                least = d;
                best = p;
            }
        }
        return best == null ? null : best.image;
    }

    private static Photo read(Path f) {
        try {
            byte[] b = Files.readAllBytes(f);
            BufferedImage i = b.length > 2 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 ? ImageIO.read(new ByteArrayInputStream(b)) : null;
            if (i == null || b.length > 2_000_000 || Math.max(i.getWidth(), i.getHeight()) > 1_024) throw new IllegalStateException("쓸 수 없는 상품 사진: " + f.getFileName());
            return new Photo(new AiImage(b, i.getWidth(), i.getHeight()), look(b));
        } catch (IOException e) {
            throw new UncheckedIOException("상품 사진을 읽지 못함: " + f.getFileName(), e);
        }
    }

    private static int[] look(byte[] jpeg) throws IOException {
        BufferedImage from = ImageIO.read(new ByteArrayInputStream(jpeg)), to = new BufferedImage(SIDE * 8, SIDE * 8, BufferedImage.TYPE_INT_RGB);
        if (from == null) throw new IOException("사진이 아님");
        Graphics2D g = to.createGraphics();
        g.setColor(Color.WHITE);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(from, 0, 0, SIDE * 8, SIDE * 8, null);
        g.dispose();
        int[] out = new int[SIDE * SIDE * 3];
        for (int y = 0; y < SIDE * 8; y++) for (int x = 0; x < SIDE * 8; x++) {
            int rgb = to.getRGB(x, y), at = (y / 8 * SIDE + x / 8) * 3;
            out[at] += rgb >> 16 & 0xFF;
            out[at + 1] += rgb >> 8 & 0xFF;
            out[at + 2] += rgb & 0xFF;
        }
        for (int i = 0; i < out.length; i++) out[i] /= 64;
        return out;
    }
}
