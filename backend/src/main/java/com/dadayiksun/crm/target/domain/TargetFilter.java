package com.dadayiksun.crm.target.domain;

import java.time.LocalDate;
import java.util.Locale;

import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.target.domain.TargetCandidate.ServiceType;

/**
 * 연락 대상 목록 거르기 (FR-TGT-005, #440). 주소 {@code ?service=vaccine|grooming&period=3m|6m|all}.
 * 탭 숫자(요약)는 거르지 않은 값 그대로다: 거르기는 목록에서 찾기 쉽게 하는 것뿐이다.
 *
 * @param service      이 서비스 예정 항목만. null이면 전체
 * @param missedMonths 누락 탭에서 누락 판정일이 최근 n개월 안인 것만. null이면 전체 (다른 탭에는 쓰지 않음)
 */
public record TargetFilter(ServiceType service, Integer missedMonths) {

    public static final TargetFilter NONE = new TargetFilter(null, null);

    public static TargetFilter parse(String service, String period) {
        return new TargetFilter(parseService(service), parsePeriod(period));
    }

    public boolean keeps(TargetCandidate c, TargetTab tab, LocalDate today) {
        if (service != null && c.serviceType() != service) {
            return false;
        }
        return tab != TargetTab.MISSED || missedMonths == null || c.missedAt() == null
                || !c.missedAt().isBefore(today.minusMonths(missedMonths));
    }

    private static ServiceType parseService(String raw) {
        if (raw == null || raw.isBlank() || "all".equalsIgnoreCase(raw.trim())) {
            return null;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "vaccine" -> ServiceType.VACCINE;
            case "grooming" -> ServiceType.GROOMING;
            default -> throw invalid();
        };
    }

    private static Integer parsePeriod(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "3m" -> 3;
            case "6m" -> 6;
            case "all" -> null;
            default -> throw invalid();
        };
    }

    private static ApiException invalid() {
        return new ApiException(ErrorCode.VALIDATION_FAILED, ErrorCode.VALIDATION_FALLBACK_MESSAGE);
    }
}
