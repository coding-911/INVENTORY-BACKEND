package kr.co.unipoint.asset.importing.domain;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * 받는 첨부 형식(#104, {@code ck_files_2}). 확장자와 파일 앞부분 서명이 같은 형식이어야 한다. 브라우저가 보낸 Content-Type은 보지 않는다.
 */
public enum FileFormat {
    PDF("application/pdf", "pdf", List.of("pdf"), new byte[] {'%', 'P', 'D', 'F', '-'}),
    JPEG("image/jpeg", "jpg", List.of("jpg", "jpeg"), new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF}),
    PNG("image/png", "png", List.of("png"), new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A});

    /** 오류 상세에 보이는 허용 확장자. */
    public static final List<String> ALLOWED_EXTENSIONS = List.of("pdf", "jpg", "jpeg", "png");

    private final String contentType;
    private final String storedExtension;
    private final List<String> extensions;
    private final byte[] signature;

    FileFormat(String contentType, String storedExtension, List<String> extensions, byte[] signature) {
        this.contentType = contentType;
        this.storedExtension = storedExtension;
        this.extensions = extensions;
        this.signature = signature;
    }

    public String contentType() {
        return contentType;
    }

    /** 디스크에 저장할 때 붙이는 확장자. JPEG는 .jpeg로 와도 .jpg로 둔다. */
    public String storedExtension() {
        return storedExtension;
    }

    /** 확장자(대소문자 무관)와 내용 서명이 함께 맞는 형식. 없으면 빈 값. */
    public static Optional<FileFormat> detect(String fileName, byte[] content) {
        String extension = extension(fileName);
        return Arrays.stream(values())
                .filter(f -> f.extensions.contains(extension) && f.startsWithSignature(content))
                .findFirst();
    }

    private boolean startsWithSignature(byte[] content) {
        if (content.length < signature.length) {
            return false;
        }
        return Arrays.equals(content, 0, signature.length, signature, 0, signature.length);
    }

    private static String extension(String fileName) {
        if (fileName == null) {
            return "";
        }
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
