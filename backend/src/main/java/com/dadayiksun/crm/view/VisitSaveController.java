package com.dadayiksun.crm.view;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.dadayiksun.crm.auth.domain.CurrentStaff;
import com.dadayiksun.crm.common.response.ApiResponse;
import com.dadayiksun.crm.common.web.IdempotencyFilter;
import com.dadayiksun.crm.visit.dto.RecordVisitRequest;

/** 계약 C8 방문 기록 (S-09, API 설계 3-5, FR-VIS-001 · 002). 출력이 cycle 값을 합치므로 조립 자리에 둔다 (4-1). */
@RestController
public class VisitSaveController {

    private final VisitSaveAssembler assembler;

    public VisitSaveController(VisitSaveAssembler assembler) {
        this.assembler = assembler;
    }

    /** 처음 저장은 201, 같은 요청 번호(Idempotency-Key)로 이미 저장돼 있던 재전송은 200 (#625) */
    @PostMapping("/api/pets/{petId}/visits")
    public ResponseEntity<ApiResponse<VisitSaveAssembler.Response>> record(@PathVariable("petId") long petId,
            @RequestBody RecordVisitRequest body, CurrentStaff staff,
            @RequestHeader(value = IdempotencyFilter.HEADER, required = false) String requestKey) {
        VisitSaveAssembler.Saved saved = assembler.record(petId, body, staff, requestKey);
        return ResponseEntity.status(saved.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(ApiResponse.of(saved.response()));
    }
}
