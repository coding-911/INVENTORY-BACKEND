package kr.co.unipoint.asset.importing.domain;

/**
 * 첨부 대상 종류 ({@code importing.files.target_type}, {@code ck_files_1}). 지금은 거래 문서 하나다(API 명세서 1.15).
 *
 * @param folder 디스크 저장 경로의 첫 폴더
 */
public enum AttachmentTargetType {
    TRADE_DOCUMENT("trade-document");

    private final String folder;

    AttachmentTargetType(String folder) {
        this.folder = folder;
    }

    public String folder() {
        return folder;
    }
}
