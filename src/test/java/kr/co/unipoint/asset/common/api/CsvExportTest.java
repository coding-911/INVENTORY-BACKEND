package kr.co.unipoint.asset.common.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;

/** 목록 내보내기 CSV (TB11): BOM·CRLF·RFC 4180 따옴표·수식 막기·줄 수 제한. */
class CsvExportTest {

    @Test
    void BOM과_CRLF로_쓰고_쉼표_따옴표_줄바꿈이_있는_칸은_감싼다() {
        byte[] bytes = CsvExport.write(
                List.of("이름", "메모"), List.of(List.of("UPS, 10kVA", "말 \"큰\" 것"), List.of("줄\n바꿈", "보통")));

        assertThat(Arrays.copyOf(bytes, 3)).containsExactly(0xEF, 0xBB, 0xBF);
        assertThat(new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8))
                .isEqualTo("이름,메모\r\n\"UPS, 10kVA\",\"말 \"\"큰\"\" 것\"\r\n\"줄\n바꿈\",보통\r\n");
    }

    @Test
    void 수식으로_읽힐_글자는_앞에_따옴표를_붙이고_숫자는_그대로_둔다() {
        assertThat(CsvExport.cell("=SUM(A1)")).isEqualTo("'=SUM(A1)");
        assertThat(CsvExport.cell("+1")).isEqualTo("'+1");
        assertThat(CsvExport.cell("-2")).isEqualTo("'-2");
        assertThat(CsvExport.cell("@cmd")).isEqualTo("'@cmd");
        assertThat(CsvExport.cell("\tx")).isEqualTo("'\tx");
        assertThat(CsvExport.cell("\rx")).isEqualTo("\"'\rx\"");
        assertThat(CsvExport.cell("=1,2")).isEqualTo("\"'=1,2\"");
        assertThat(CsvExport.cell("a=b")).isEqualTo("a=b");

        assertThat(CsvExport.cell(-2)).isEqualTo("-2");
        assertThat(CsvExport.cell(new BigDecimal("1234567.5000"))).isEqualTo("1234567.5000");
        assertThat(CsvExport.cell(new BigDecimal("1E+3"))).isEqualTo("1000");
        assertThat(CsvExport.cell(null)).isEmpty();
        assertThat(CsvExport.cell(LocalDate.of(2026, 12, 22))).isEqualTo("2026-12-22");
        assertThat(CsvExport.cell(OffsetDateTime.of(2026, 12, 22, 1, 5, 0, 0, ZoneOffset.UTC)))
                .isEqualTo("2026-12-22 10:05");
    }

    @Test
    void 응답은_text_csv이고_한글_파일_이름에_날짜를_붙인다() {
        ResponseEntity<byte[]> response =
                CsvExport.response("재고_제품별", LocalDate.of(2026, 12, 22), List.of("a"), List.of());

        assertThat(response.getHeaders().getContentType()).hasToString("text/csv;charset=UTF-8");
        assertThat(response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION))
                .startsWith("attachment;")
                .contains("filename*=UTF-8''%EC%9E%AC%EA%B3%A0_%EC%A0%9C%ED%92%88%EB%B3%84_2026-12-22.csv");
    }

    @Test
    void 모든_쪽을_읽고_50000줄이_넘으면_첫_쪽에서_멈춘다() {
        List<Integer> all = IntStream.range(0, 2_500).boxed().toList();
        assertThat(CsvExport.fetchAll(p -> page(all, p, all.size()), Sort.unsorted()))
                .isEqualTo(all);

        int[] calls = {0};
        assertThatThrownBy(() -> CsvExport.fetchAll(
                        p -> {
                            calls[0]++;
                            return page(List.of(), p, CsvExport.MAX_ROWS + 1L);
                        },
                        Sort.unsorted()))
                .isInstanceOfSatisfying(
                        BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.EXPORT_TOO_LARGE));
        assertThat(calls[0]).isEqualTo(1);
    }

    private static Page<Integer> page(List<Integer> all, Pageable pageable, long total) {
        int from = (int) Math.min(pageable.getOffset(), all.size());
        int to = Math.min(from + pageable.getPageSize(), all.size());
        return new PageImpl<>(all.subList(from, to), pageable, total);
    }
}
