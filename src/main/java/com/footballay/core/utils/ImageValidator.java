package com.footballay.core.utils;

import jakarta.annotation.Nullable;
import jakarta.validation.constraints.NotNull;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

@Component
public class ImageValidator {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ImageValidator.class);
    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

    /**
     * 파일이 비어있는지 확인
     * @param file 업로드할 파일
     */
    public void validateFileNotEmpty(@Nullable MultipartFile file) {
        if (file == null) {
            throw new IllegalArgumentException("파일이 null 입니다.");
        }
        if (file.isEmpty()) {
            throw new IllegalArgumentException("파일이 비어 있습니다.");
        }
    }

    /**
     * 파일의 Content Type 이 일치하는지 확인
     * @param file 업로드할 파일
     */
    public void validateContentType(@Nullable MultipartFile file, @NotNull String... allowContentTypes) {
        validateFileNotEmpty(file);
        assert file != null;
        if (allowContentTypes.length == 0) {
            return;
        }
        String contentType = file.getContentType();
        for (String memeType : allowContentTypes) {
            if (memeType.equalsIgnoreCase(contentType)) {
                return;
            }
        }
        throw new IllegalArgumentException("파일의 형식이 일치하지 않습니다. 주어진 파일형식=" + contentType + " 허용된 파일형식=" + Arrays.toString(allowContentTypes));
    }

    /**
     * 파일의 실제 서명(첫 8바이트)이 PNG 인지 확인
     * @param file 업로드할 파일
     */
    public void validatePngSignature(@Nullable MultipartFile file) {
        validateFileNotEmpty(file);
        assert file != null;
        try (InputStream inputStream = file.getInputStream()) {
            if (!Arrays.equals(inputStream.readNBytes(PNG_SIGNATURE.length), PNG_SIGNATURE)) {
                throw new IllegalArgumentException("파일의 서명이 PNG 와 일치하지 않습니다.");
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("파일을 분석하는 중 오류가 발생했습니다.", e);
        }
    }

    /**
     * 이미지의 크기 확인
     * @param file 업로드할 파일
     */
    public void validateImageDimensions(@Nullable MultipartFile file, int width, int height) {
        try {
            validateFileNotEmpty(file);
            assert file != null;
            BufferedImage image = ImageIO.read(file.getInputStream());
            if (image == null) {
                throw new IllegalArgumentException("유효한 이미지 파일이 아닙니다.");
            }
            int imgWidth = image.getWidth();
            int imgHeight = image.getHeight();
            if (imgWidth != width || imgHeight != height) {
                throw new IllegalArgumentException("이미지의 크기는 " + width + "px x " + height + "px이어야 합니다.");
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("이미지 파일을 읽는 중 오류가 발생했습니다.", e);
        }
    }
}
