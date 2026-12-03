package kr.co.unipoint.asset.project.domain;

import java.util.UUID;

/**
 * 프로젝트 만들기·수정의 값. 수정에서 null은 그대로 둔다.
 *
 * @param customerId 주 고객사
 */
public record ProjectFields(String projectName, UUID customerId, String note) {}
