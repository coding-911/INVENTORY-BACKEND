package kr.co.unipoint.asset.importing.application;

import java.util.Optional;
import org.springframework.core.io.Resource;

/** 첨부 파일 디스크 저장. 구현은 {@code infrastructure/storage}. 웹 서버가 이 폴더를 직접 서비스하지 않는다(#104). */
public interface AttachmentStorage {

    /** 최상위 폴더 아래 {@code storageKey}에 쓴다. 임시 파일로 쓴 뒤 같은 폴더 안에서 이름을 바꿔 확정한다. 이미 있으면 덮어쓰지 않고 실패한다. */
    void store(String storageKey, byte[] content);

    /** 저장한 파일. 디스크에 없으면 빈 값. */
    Optional<Resource> open(String storageKey);

    /** 방금 쓴 파일을 지운다. 첨부 행 저장이 실패해 어느 첨부에도 속하지 않은 파일만 지운다(영구 보관 대상이 아님). */
    void discard(String storageKey);
}
