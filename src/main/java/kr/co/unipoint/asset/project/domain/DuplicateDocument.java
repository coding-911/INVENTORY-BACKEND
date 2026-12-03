package kr.co.unipoint.asset.project.domain;

import java.util.UUID;

/** 문서번호가 겹친 기존 문서. 400 {@code DOCUMENT_NO_DUPLICATE}의 {@code details}로 보낸다(INV-31). */
public record DuplicateDocument(UUID id, String documentNo, String status, boolean deleted) {}
