package com.shop.ai.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 실제 업체에는 골라 둔 상품 사진 파일만 나간다 */
class ProductPhotosTest {

    @TempDir
    Path dir;

    private static byte[] jpeg(int w, int h, Color a, Color b, float quality) throws Exception {
        BufferedImage i = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = i.createGraphics();
        g.setPaint(new GradientPaint(0, 0, a, w, h, b));
        g.fillRect(0, 0, w, h);
        g.setColor(Color.DARK_GRAY);
        g.fillOval(w / 4, h / 4, w / 2, h / 2);
        g.dispose();
        ImageWriter wr = ImageIO.getImageWritersByFormatName("jpeg").next();
        ImageWriteParam p = wr.getDefaultWriteParam();
        p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        p.setCompressionQuality(quality);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (var s = ImageIO.createImageOutputStream(out)) {
            wr.setOutput(s);
            wr.write(null, new IIOImage(i, null, null), p);
        }
        wr.dispose();
        return out.toByteArray();
    }

    private static AiImage sent(byte[] b) { return AiImage.of(Base64.getEncoder().encodeToString(b)); }

    @Test
    @DisplayName("줄이고 다시 압축한 상품 사진을 알아보고, 올린 바이트가 아니라 골라 둔 파일을 돌려준다")
    void sendsTheChosenFile() throws Exception {
        byte[] coat = jpeg(768, 1024, Color.WHITE, Color.PINK, 0.95f), knit = jpeg(768, 1024, Color.WHITE, Color.BLUE, 0.95f);
        Files.write(dir.resolve("coat.jpg"), coat);
        Files.write(dir.resolve("knit.jpg"), knit);
        ProductPhotos photos = ProductPhotos.of(dir.toString());
        assertThat(photos.same(sent(jpeg(576, 768, Color.WHITE, Color.PINK, 0.6f))).jpeg()).isEqualTo(coat);
        assertThat(photos.same(sent(jpeg(576, 768, Color.WHITE, Color.BLUE, 0.6f))).jpeg()).isEqualTo(knit);
    }

    @Test
    @DisplayName("다른 사진, 모양이 다른 사진, 빈 폴더면 보낼 것이 없다")
    void refusesOthers() throws Exception {
        Files.write(dir.resolve("coat.jpg"), jpeg(768, 1024, Color.WHITE, Color.PINK, 0.95f));
        ProductPhotos photos = ProductPhotos.of(dir.toString());
        assertThat(photos.same(sent(jpeg(768, 1024, Color.WHITE, Color.GREEN, 0.95f)))).isNull();
        assertThat(photos.same(sent(jpeg(1024, 768, Color.WHITE, Color.PINK, 0.95f)))).isNull();
        assertThat(ProductPhotos.of("").isEmpty()).isTrue();
        assertThat(ProductPhotos.of(null).same(sent(jpeg(100, 100, Color.WHITE, Color.PINK, 0.9f)))).isNull();
    }

    @Test
    @DisplayName("JPEG가 아닌 파일이 섞여 있으면 켜지지 않는다")
    void refusesBrokenFolder() throws Exception {
        Files.writeString(dir.resolve("note.jpg"), "not a photo");
        assertThatThrownBy(() -> ProductPhotos.of(dir.toString())).isInstanceOf(IllegalStateException.class);
    }
}
