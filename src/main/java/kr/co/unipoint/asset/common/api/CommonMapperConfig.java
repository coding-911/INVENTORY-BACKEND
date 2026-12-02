package kr.co.unipoint.asset.common.api;

import org.mapstruct.InjectionStrategy;
import org.mapstruct.MapperConfig;
import org.mapstruct.MappingConstants;
import org.mapstruct.ReportingPolicy;

/**
 * 모든 MapStruct 매퍼의 공통 설정 (docs/dev/conventions.md 3절). 매퍼는 {@code @Mapper(config = CommonMapperConfig.class)}로 만든다.
 *
 * <p>응답 필드가 하나라도 채워지지 않으면 빌드가 실패한다({@code unmappedTargetPolicy = ERROR}). 매퍼는 조회 결과(View)를 응답·모듈 간 DTO로
 * 바꾸는 데만 쓰고 계산·권한 판단을 넣지 않는다.
 */
@MapperConfig(
        componentModel = MappingConstants.ComponentModel.SPRING,
        injectionStrategy = InjectionStrategy.CONSTRUCTOR,
        unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface CommonMapperConfig {}
