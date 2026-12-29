package com.footballay.core.domain.football.preference.util;

import com.footballay.core.util.CustomPhotoMultipartGenerator;
import com.footballay.core.utils.ImageValidator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 커스텀 선수 사진이 실제 150x150 PNG 일 때만 통과하는지 검증합니다.
 */
class PreferenceValidatorTest {

    private final PreferenceValidator validator = new PreferenceValidator(new ImageValidator());

    @Test
    @DisplayName("150x150 PNG 는 통과한다")
    void acceptsValidPng() {
        assertThat(validator.isValidPlayerCustomPhotoImage(CustomPhotoMultipartGenerator.generate())).isTrue();
    }

    @Test
    @DisplayName("Content-Type 만 PNG 로 속인 JPEG 는 거절한다")
    void rejectsJpegDeclaredAsPng() throws IOException {
        assertThat(validator.isValidPlayerCustomPhotoImage(declaredAsPng(image("jpg", 150, 150)))).isFalse();
    }

    @Test
    @DisplayName("Content-Type 만 PNG 로 속인 텍스트는 거절한다")
    void rejectsTextDeclaredAsPng() {
        byte[] text = "not an image".getBytes(StandardCharsets.UTF_8);
        assertThat(validator.isValidPlayerCustomPhotoImage(declaredAsPng(text))).isFalse();
    }

    @Test
    @DisplayName("PNG 서명보다 짧은 파일은 거절한다")
    void rejectsFileShorterThanSignature() throws IOException {
        byte[] truncated = Arrays.copyOf(image("png", 150, 150), 4);
        assertThat(validator.isValidPlayerCustomPhotoImage(declaredAsPng(truncated))).isFalse();
    }

    @Test
    @DisplayName("서명만 PNG 이고 내용이 깨진 파일은 거절한다")
    void rejectsCorruptedPng() throws IOException {
        byte[] signatureOnly = Arrays.copyOf(image("png", 150, 150), 8);
        assertThat(validator.isValidPlayerCustomPhotoImage(declaredAsPng(signatureOnly))).isFalse();
    }

    @Test
    @DisplayName("크기가 다른 PNG 는 거절한다")
    void rejectsWrongDimensions() throws IOException {
        assertThat(validator.isValidPlayerCustomPhotoImage(declaredAsPng(image("png", 151, 150)))).isFalse();
    }

    private static MultipartFile declaredAsPng(byte[] content) {
        return new MockMultipartFile("file", "photo.png", "image/png", content);
    }

    private static byte[] image(String format, int width, int height) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), format, out);
        return out.toByteArray();
    }
}
