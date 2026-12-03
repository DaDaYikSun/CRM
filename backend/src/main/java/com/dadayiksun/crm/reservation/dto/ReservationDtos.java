package com.dadayiksun.crm.reservation.dto;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

/** 예약 API 입출력 (API 설계 3-11 · 3-2). 시각은 한국 시간 'HH:mm' 문자열로 준다 */
public final class ReservationDtos {

    private ReservationDtos() {
    }

    /** POST 입력. PATCH도 같은 모양이고 petId · serviceType은 읽지 않는다 (바꾸지 않음) */
    public record ReservationRequest(Long petId, String serviceType, LocalDate reservedOn, LocalTime startTime,
            Long groomerStaffId, List<Long> vaccineTypeIds, String memo) {
    }

    public record CreatedResponse(long reservationId, String endTime) {
    }

    public record StatusResponse(String status) {
    }

    /** 노쇼 표시 결과와 그 아이가 다시 연락 대상에 나오는 날 (POL-RSV-010) */
    public record NoShowResponse(String status, LocalDate nextContactDate) {
    }

    /** 보호자의 노쇼 수. 2번 이상이면 예약 모달이 경고를 띄운다 (POL-RSV-022, FR-RSV-012). 기준은 화면이 안다 */
    public record NoShowCountResponse(int count) {
    }

    public record VaccineType(long vaccineTypeId, String name) {
    }

    public record Groomer(long staffId, String name) {
    }

    /** 예약표 한 줄. guardianName · fromContact는 미용사에게 null (POL-RSV-003, #432) */
    public record ReservationLine(long reservationId, long petId, String petName, String guardianName,
            String phoneLast4, String serviceType, List<VaccineType> vaccineTypes, LocalDate reservedOn,
            String startTime, String endTime, Groomer groomer, String status, String memo, Boolean fromContact) {
    }

    /** GET /api/options/reservation-settings. closedWeekdays는 MON~SUN */
    public record SettingsResponse(String openTime, String closeTime, List<String> closedWeekdays, int vaccineMinutes,
            Map<String, Integer> groomMinutes, int vaccinePerSlot) {
    }
}
