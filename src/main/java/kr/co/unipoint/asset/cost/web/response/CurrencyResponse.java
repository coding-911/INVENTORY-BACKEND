package kr.co.unipoint.asset.cost.web.response;

/**
 * 응답 객체 {@code Currency} (API 명세서 3절).
 *
 * @param minorUnit 소수 자리(표시·반올림)
 */
public record CurrencyResponse(String code, String name, int minorUnit, boolean isActive) {}
