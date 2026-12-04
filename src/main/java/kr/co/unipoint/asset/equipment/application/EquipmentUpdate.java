package kr.co.unipoint.asset.equipment.application;

import java.util.UUID;

/**
 * 장비 시리얼·메모 수정 (API 목록 "장비 시리얼·메모 수정").
 *
 * @param serialNo 바꿀 때만. null이면 그대로
 * @param note 바꿀 때만. null이면 그대로, 빈 문자열이면 지운다
 * @param reason 확인된 시리얼을 바꿀 때 필수
 * @param reviewerId 확인된 시리얼을 바꿀 때 필수. 사후 확인 요청을 받을 승인자
 */
public record EquipmentUpdate(String serialNo, String note, String reason, UUID reviewerId, int version) {}
