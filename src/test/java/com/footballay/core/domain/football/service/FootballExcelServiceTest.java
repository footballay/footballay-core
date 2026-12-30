package com.footballay.core.domain.football.service;

import com.footballay.core.domain.football.persistence.Player;
import com.footballay.core.domain.football.repository.PlayerRepository;
import com.footballay.core.util.CustomPhotoMultipartGenerator;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 선수 엑셀 내보내기와 가져오기가 실제 XLSX 파일로 동작하는지 검증합니다.
 */
class FootballExcelServiceTest {

    private PlayerRepository playerRepository;
    private FootballExcelService excelService;

    @BeforeEach
    void setUp() {
        playerRepository = mock(PlayerRepository.class);
        excelService = new FootballExcelService(playerRepository);
    }

    @Test
    @DisplayName("내보낸 엑셀에 선수 정보와 사진이 들어간다")
    void createPlayerExcel_writesPlayerRowAndPhoto(@TempDir Path tempDir) throws IOException {
        Path photo = tempDir.resolve("photo.png");
        Files.write(photo, CustomPhotoMultipartGenerator.generate().getBytes());
        Player player = player(10L, "Son", "손흥민", 7);
        player.setPhotoUrl(photo.toUri().toString());

        try (XSSFWorkbook workbook = new XSSFWorkbook(excelService.createPlayerExcel(List.of(player)))) {
            var row = workbook.getSheet("Players").getRow(1);
            assertThat(row.getCell(0).getNumericCellValue()).isEqualTo(10);
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("Son");
            assertThat(row.getCell(2).getStringCellValue()).isEqualTo("손흥민");
            assertThat(row.getCell(3).getNumericCellValue()).isEqualTo(7);
            assertThat(workbook.getAllPictures()).hasSize(1);
        }
    }

    @Test
    @DisplayName("내보낸 엑셀을 다시 올리면 한글 이름과 등번호가 반영된다")
    void updatePlayerDetails_appliesExportedFile() throws IOException {
        ByteArrayInputStream exported = excelService.createPlayerExcel(List.of(player(10L, "Son", "손흥민", 7)));
        Player stored = player(10L, "Son", null, null);
        when(playerRepository.findById(10L)).thenReturn(Optional.of(stored));

        excelService.updatePlayerDetails(xlsx(exported.readAllBytes()));

        assertThat(stored.getKoreanName()).isEqualTo("손흥민");
        assertThat(stored.getNumber()).isEqualTo(7);
        verify(playerRepository).save(stored);
    }

    @Test
    @DisplayName("엑셀이 아닌 파일은 거절하고 아무것도 저장하지 않는다")
    void updatePlayerDetails_rejectsNonExcelFile() {
        MockMultipartFile file = xlsx("not an excel file".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> excelService.updatePlayerDetails(file)).isInstanceOf(RuntimeException.class);

        verify(playerRepository, never()).save(any());
    }

    private static Player player(Long id, String name, String koreanName, Integer number) {
        return Player.builder().id(id).name(name).koreanName(koreanName).number(number).preventUnlink(false).build();
    }

    private static MockMultipartFile xlsx(byte[] content) {
        return new MockMultipartFile(
                "file",
                "players.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                content);
    }
}
