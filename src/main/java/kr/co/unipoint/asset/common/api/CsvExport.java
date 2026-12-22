package kr.co.unipoint.asset.common.api;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/**
 * 목록 내보내기(CSV, TB11). 목록 API와 같은 조건·정렬로 모든 쪽을 읽어 파일 하나로 보낸다. 공통 응답 틀 대신 파일 자체를 보내고, 오류는 공통 틀이다.
 *
 * <ul>
 *   <li>UTF-8 + BOM(엑셀이 한글을 바로 연다), 줄 끝 CRLF, RFC 4180 따옴표(쉼표·따옴표·줄바꿈이 있으면 감싸고 따옴표는 두 번)
 *   <li>글자 칸이 {@code = + - @}·탭·CR로 시작하면 앞에 {@code '}를 붙여 엑셀이 수식으로 실행하지 않게 한다. 숫자 칸은 그대로다
 *   <li>수량은 정수, 금액은 소수 그대로(천 단위 쉼표 없음), 날짜 {@code yyyy-MM-dd}, 시각 {@code yyyy-MM-dd HH:mm}(서울)
 *   <li>{@value #MAX_ROWS}줄이 넘으면 400 {@code EXPORT_TOO_LARGE}
 * </ul>
 */
public final class CsvExport {

    /** 한 파일의 최대 줄 수(머리 줄 빼고). */
    public static final int MAX_ROWS = 50_000;

    /** 목록 조회를 한 번에 읽는 줄 수. 화면 목록의 최대(200)보다 크게 읽어 왕복을 줄인다. */
    static final int PAGE_SIZE = 1_000;

    private static final byte[] BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final MediaType TEXT_CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private CsvExport() {}

    /** 모든 쪽을 읽어 한 목록으로 준다. 첫 쪽의 전체 건수가 {@value #MAX_ROWS}를 넘으면 더 읽지 않고 400. */
    public static <T> List<T> fetchAll(Function<Pageable, Page<T>> query, Sort sort) {
        List<T> rows = new ArrayList<>();
        forEachPage(query, sort, rows::addAll);
        return rows;
    }

    /** 쪽마다 {@code consumer}를 부른다. 한 행이 여러 줄이 되는 내보내기(문서 → 품목)는 쌓은 줄 수를 {@link #checkSize}로 따로 본다. */
    public static <T> void forEachPage(Function<Pageable, Page<T>> query, Sort sort, Consumer<List<T>> consumer) {
        for (int page = 0; ; page++) {
            Page<T> found = query.apply(PageRequest.of(page, PAGE_SIZE, sort));
            checkSize(found.getTotalElements());
            consumer.accept(found.getContent());
            if (!found.hasNext()) {
                return;
            }
        }
    }

    /** 줄 수가 {@value #MAX_ROWS}를 넘으면 400 {@code EXPORT_TOO_LARGE}. */
    public static void checkSize(long rows) {
        if (rows > MAX_ROWS) {
            throw new BusinessException(ErrorCode.EXPORT_TOO_LARGE);
        }
    }

    /**
     * 내려받기 응답. 파일 이름은 {@code 이름_yyyy-MM-dd.csv}이고 {@code filename*=UTF-8''…}로 보낸다.
     *
     * @param name 한글 파일 이름(날짜 앞까지). 예: {@code 재고_제품별}
     * @param date 파일 이름에 붙일 날짜
     * @param rows 칸 값: 글자·숫자({@link Number})·{@link LocalDate}·{@link OffsetDateTime}. null은 빈 칸
     */
    public static ResponseEntity<byte[]> response(
            String name, LocalDate date, List<String> header, List<? extends List<?>> rows) {
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(name + "_" + date + ".csv", StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(TEXT_CSV)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .body(write(header, rows));
    }

    /** BOM + 머리 줄 + 줄들. */
    static byte[] write(List<String> header, List<? extends List<?>> rows) {
        StringBuilder text = new StringBuilder();
        appendLine(text, header);
        for (List<?> row : rows) {
            appendLine(text, row);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(text.length() * 2 + BOM.length);
        out.writeBytes(BOM);
        out.writeBytes(text.toString().getBytes(StandardCharsets.UTF_8));
        return out.toByteArray();
    }

    private static void appendLine(StringBuilder text, List<?> cells) {
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                text.append(',');
            }
            text.append(cell(cells.get(i)));
        }
        text.append("\r\n");
    }

    /** 칸 하나를 CSV 글자로. */
    static String cell(Object value) {
        return switch (value) {
            case null -> "";
            case BigDecimal decimal -> decimal.toPlainString();
            case Number number -> number.toString();
            case LocalDate date -> date.toString();
            case OffsetDateTime time -> time.atZoneSameInstant(SEOUL).format(DATE_TIME);
            default -> quote(guard(value.toString()));
        };
    }

    /** 엑셀이 수식으로 읽는 첫 글자 앞에 {@code '}를 붙인다(CSV injection). */
    private static String guard(String text) {
        if (text.isEmpty()) {
            return text;
        }
        char first = text.charAt(0);
        return first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r'
                ? "'" + text
                : text;
    }

    private static String quote(String text) {
        boolean needs =
                text.indexOf(',') >= 0 || text.indexOf('"') >= 0 || text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0;
        return needs ? '"' + text.replace("\"", "\"\"") + '"' : text;
    }
}
