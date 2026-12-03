package com.dadayiksun.crm.reservation.controller;

import java.time.LocalDate;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.dadayiksun.crm.auth.domain.CurrentStaff;
import com.dadayiksun.crm.auth.domain.Role;
import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.response.ApiResponse;
import com.dadayiksun.crm.common.response.ErrorResponse;
import com.dadayiksun.crm.reservation.dto.ReservationDtos.CreatedResponse;
import com.dadayiksun.crm.reservation.dto.ReservationDtos.Groomer;
import com.dadayiksun.crm.reservation.dto.ReservationDtos.NoShowCountResponse;
import com.dadayiksun.crm.reservation.dto.ReservationDtos.NoShowResponse;
import com.dadayiksun.crm.reservation.dto.ReservationDtos.ReservationLine;
import com.dadayiksun.crm.reservation.dto.ReservationDtos.ReservationRequest;
import com.dadayiksun.crm.reservation.dto.ReservationDtos.SettingsResponse;
import com.dadayiksun.crm.reservation.dto.ReservationDtos.StatusResponse;
import com.dadayiksun.crm.reservation.service.ReservationCommands;
import com.dadayiksun.crm.reservation.service.ReservationService;

/**
 * 예약 API (API 설계 3-11 · 3-2, FR-RSV-001~003, #431). 만들기 · 고치기 · 취소는 데스크 · 관리자 (POL-RSV-002):
 * RoleAccessRules 기본(표에 없으면 관리자 · 데스크)이 막고, 여기서도 한 번 더 본다 (NFR-SEC-002).
 * 미용사 예약표 보기 · 칸 가리기는 #432.
 */
@RestController
public class ReservationController {

    private final ReservationService service;

    public ReservationController(ReservationService service) {
        this.service = service;
    }

    @GetMapping("/api/reservations")
    public ApiResponse<List<ReservationLine>> lines(
            @RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam("to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(value = "serviceType", required = false) String serviceType,
            @RequestParam(value = "vaccineTypeId", required = false) Long vaccineTypeId, CurrentStaff staff) {
        List<ReservationLine> lines = service.lines(from, to, serviceType, vaccineTypeId);
        return ApiResponse.of(staff.role() == Role.GROOMER ? lines.stream().map(ReservationController::forGroomer).toList()
                : lines);
    }

    /**
     * 미용사에게는 POL-RSV-003의 칸만 (아이 이름 · 서비스(접종이면 종류) · 시간 · 담당 미용사 · 예약 메모 · 번호 뒤 4자리, #432).
     * 보호자 이름과 연락 기록 연결은 가린다 (연락 기록 · 보호자 정보 거부, POL-ACC-011). 번호는 모든 역할이 뒤 4자리만 받는다
     */
    static ReservationLine forGroomer(ReservationLine l) {
        return new ReservationLine(l.reservationId(), l.petId(), l.petName(), null, l.phoneLast4(), l.serviceType(),
                l.vaccineTypes(), l.reservedOn(), l.startTime(), l.endTime(), l.groomer(), l.status(), l.memo(), null);
    }

    @PostMapping("/api/reservations")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<CreatedResponse> create(@RequestBody ReservationRequest body, CurrentStaff staff) {
        staff.require(Role.ADMIN, Role.DESK);
        if (body.petId() == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, ErrorCode.required("아이"),
                    List.of(new ErrorResponse.FieldError("petId", ErrorCode.required("아이"))));
        }
        ReservationCommands.Created created = service.create(new ReservationCommands.Draft(body.petId(),
                body.serviceType(), body.vaccineTypeIds(), body.reservedOn(), body.startTime(), body.groomerStaffId(),
                body.memo()), null, staff.staffId());
        return ApiResponse.of(new CreatedResponse(created.reservationId(), ReservationService.hhmm(created.endTime())));
    }

    @PatchMapping("/api/reservations/{id}")
    public ApiResponse<CreatedResponse> update(@PathVariable("id") long id, @RequestBody ReservationRequest body,
            CurrentStaff staff) {
        staff.require(Role.ADMIN, Role.DESK);
        // 아이 · 서비스는 바꾸지 않는다: 서비스가 지금 값으로 채운다
        var end = service.update(id, new ReservationCommands.Draft(0, null, body.vaccineTypeIds(), body.reservedOn(),
                body.startTime(), body.groomerStaffId(), body.memo()), staff.staffId());
        return ApiResponse.of(new CreatedResponse(id, ReservationService.hhmm(end)));
    }

    @PostMapping("/api/reservations/{id}/cancel")
    public ApiResponse<StatusResponse> cancel(@PathVariable("id") long id, CurrentStaff staff) {
        staff.require(Role.ADMIN, Role.DESK);
        return ApiResponse.of(new StatusResponse(service.cancel(id, staff.staffId())));
    }

    /** 노쇼 표시 → 다음 날 연락 대상 (POL-RSV-010, #436). 데스크 · 관리자 */
    @PostMapping("/api/reservations/{id}/no-show")
    public ApiResponse<NoShowResponse> noShow(@PathVariable("id") long id, CurrentStaff staff) {
        staff.require(Role.ADMIN, Role.DESK);
        return ApiResponse.of(new NoShowResponse("NO_SHOW", service.markNoShow(id, staff.staffId())));
    }

    /**
     * 보호자의 노쇼 수 (POL-RSV-022, FR-RSV-012). 예약 모달이 2번 이상이면 경고를 띄운다. 데스크 · 관리자만:
     * 표에 없는 경로라 RoleAccessRules 기본(관리자 · 데스크)이 막고 여기서도 한 번 더 본다 (NFR-SEC-002)
     */
    @GetMapping("/api/reservations/no-show-count")
    public ApiResponse<NoShowCountResponse> noShowCount(@RequestParam("guardianId") long guardianId, CurrentStaff staff) {
        staff.require(Role.ADMIN, Role.DESK);
        return ApiResponse.of(new NoShowCountResponse(service.noShowCount(guardianId)));
    }

    /** 예약 칸을 그릴 설정값 (모든 역할, /api/options/**) */
    @GetMapping("/api/options/reservation-settings")
    public ApiResponse<SettingsResponse> settings() {
        return ApiResponse.of(service.settings());
    }

    /** 담당 미용사 고르기 (활성 미용사 이름만, 모든 역할) */
    @GetMapping("/api/options/groomers")
    public ApiResponse<List<Groomer>> groomers() {
        return ApiResponse.of(service.groomers());
    }
}
