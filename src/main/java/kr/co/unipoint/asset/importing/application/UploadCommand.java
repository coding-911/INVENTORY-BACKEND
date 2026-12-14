package kr.co.unipoint.asset.importing.application;

import java.util.Set;
import java.util.UUID;
import kr.co.unipoint.asset.importing.domain.AttachmentTargetType;

/**
 * 첨부 올리기 (API 목록 "첨부 파일 올리기").
 *
 * @param originalName 받은 파일 이름(판별에 쓰지 않고 내려받을 때 돌려준다). 경로가 붙어 오면 마지막 이름만 남긴다
 * @param confirmedWarnings 사용자가 확인한 경고 코드. 예: {@code FILE_DUPLICATE}
 */
public record UploadCommand(
        AttachmentTargetType targetType,
        UUID targetId,
        String originalName,
        byte[] content,
        String note,
        Set<String> confirmedWarnings) {

    public UploadCommand {
        originalName = baseName(originalName);
        confirmedWarnings = confirmedWarnings == null ? Set.of() : Set.copyOf(confirmedWarnings);
    }

    /** 일부 브라우저·클라이언트가 보내는 경로({@code C:\fakepath\a.pdf}, {@code ../a.pdf})를 떼고 파일 이름만. */
    private static String baseName(String name) {
        if (name == null) {
            return "";
        }
        int cut = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        return name.substring(cut + 1).strip();
    }
}
