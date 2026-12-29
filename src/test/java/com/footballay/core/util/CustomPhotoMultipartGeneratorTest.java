package com.footballay.core.util;

import org.junit.jupiter.api.Test;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

public class CustomPhotoMultipartGeneratorTest {

    @Test
    void createMockMultipartFile_With150x150PngImage() throws IOException {
        MultipartFile multipartFile = CustomPhotoMultipartGenerator.generate();
        BufferedImage image = ImageIO.read(multipartFile.getInputStream());

        assertThat(multipartFile).isNotNull();
        assertThat(multipartFile.getContentType()).isEqualTo("image/png");
        assertThat(image.getWidth()).isEqualTo(150);
        assertThat(image.getHeight()).isEqualTo(150);
    }
}
