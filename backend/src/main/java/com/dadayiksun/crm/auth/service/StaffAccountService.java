package com.dadayiksun.crm.auth.service;

import java.util.List;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.auth.domain.PasswordRule;
import com.dadayiksun.crm.auth.domain.Role;
import com.dadayiksun.crm.auth.domain.Staff;
import com.dadayiksun.crm.auth.domain.StaffAccount;
import com.dadayiksun.crm.auth.domain.StaffDeactivatedEvent;
import com.dadayiksun.crm.auth.domain.StaffDeactivatingEvent;
import com.dadayiksun.crm.auth.repository.StaffRepository;
import com.dadayiksun.crm.common.audit.CurrentStaffAuditor;
import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.time.KstClock;

/**
 * 직원 계정 관리 (FR-ADM-001 · FR-ADM-007, POL-ACC-001 · 003 · 004 · 010, 계약 C16).
 * 저장 규칙(아이디 중복, 임시 비밀번호, 해시, 비활성화, 세션 지우기)은 값의 주인인 auth가 가진다.
 * admin 패키지는 화면용 Controller만 둔다 (팀 결정 K14, API 설계 3-10 · 4-2).
 */
@Service
public class StaffAccountService {

    /** 직원 추가 결과. 임시 비밀번호는 이 응답에서 한 번만 돌려준다 (정책 4-4 B-01). DB에는 해시만 있다. */
    public record Created(Long staffId, String tempPassword) {
    }

    private final StaffRepository staffRepository;
    private final PasswordEncoder passwordEncoder;
    private final StaffSessionTerminator sessionTerminator;
    private final KstClock clock;
    private final CurrentStaffAuditor currentStaff;
    private final ApplicationEventPublisher events;

    public StaffAccountService(StaffRepository staffRepository, PasswordEncoder passwordEncoder,
            StaffSessionTerminator sessionTerminator, KstClock clock, CurrentStaffAuditor currentStaff,
            ApplicationEventPublisher events) {
        this.staffRepository = staffRepository;
        this.passwordEncoder = passwordEncoder;
        this.sessionTerminator = sessionTerminator;
        this.clock = clock;
        this.currentStaff = currentStaff;
        this.events = events;
    }

    /**
     * 관리자 본인 비활성화 · 역할 변경 · 비밀번호 초기화는 서버도 막는다: 403 FORBIDDEN, 정책 4-2 '권한 없음' 공통 문구
     * (FR-ADM-001, NFR-SEC-002, API 설계 7장 12번, #327). 마지막 관리자 검사는 두지 않는다: 한 번에 한 요청이면 요청한 관리자가 활성으로 남는다.
     * shortcut: 두 관리자가 서로를 동시에 비활성화하면 0명이 될 수 있다. 관리자가 여럿이 되면 마지막 활성 관리자 검사를 잠금과 함께 더한다
     * 본인 비밀번호는 비밀번호 바꾸기(`POST /api/auth/password`)로 바꾼다.
     */
    private void rejectSelf(Long staffId) {
        if (currentStaff.getCurrentAuditor().filter(staffId::equals).isPresent()) {
            throw new ApiException(ErrorCode.FORBIDDEN);
        }
    }

    @Transactional(readOnly = true)
    public List<StaffAccount> list() {
        return staffRepository.findAllAccounts();
    }

    /** 같은 아이디가 있으면 409 LOGIN_ID_TAKEN (정책 4-2). */
    @Transactional
    public Created create(String loginId, String name, Role role) {
        String id = loginId.trim();
        if (staffRepository.existsByLoginId(id)) {
            throw new ApiException(ErrorCode.LOGIN_ID_TAKEN);
        }
        String tempPassword = PasswordRule.newTemporaryPassword();
        try {
            Long staffId = staffRepository.insert(id, passwordEncoder.encode(tempPassword), name.trim(), role);
            return new Created(staffId, tempPassword);
        } catch (DuplicateKeyException e) { // 동시에 같은 아이디로 추가한 경우
            throw new ApiException(ErrorCode.LOGIN_ID_TAKEN);
        }
    }

    /**
     * 역할 바꾸기 · 비활성화 · 다시 사용 (바꿀 칸만, API 설계 3-10). 없는 직원은 404 NOT_FOUND.
     * 비활성화하거나 역할을 바꾸면 그 직원의 세션을 모두 지운다. 비활성화는 POL-ACC-004 · R5,
     * 역할 변경은 세션에 남은 옛 역할로 계속 쓰지 못하게 하기 위해서다 [제안].
     */
    @Transactional
    public void update(Long staffId, Role role, Boolean active) {
        Staff staff = staffRepository.findById(staffId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        if (role != null || active != null) {
            rejectSelf(staffId);
        }
        boolean deactivating = Boolean.FALSE.equals(active) && staff.active();
        if (deactivating) {
            // 잠금 순서 설정 행 → 직원 행 → 예약 행: 직원 행을 바꾸는 어떤 UPDATE(역할 포함)보다 먼저 예약 쓰기 잠금을 잡는다.
            // 예약 저장 · 방문 저장과 서로 기다려 교착하지 않게 (POL-RSV-020, #633)
            events.publishEvent(new StaffDeactivatingEvent(staffId));
        }
        boolean endSessions = false;
        if (role != null && role != staff.role()) {
            staffRepository.updateRole(staffId, role);
            endSessions = true;
        }
        if (active != null && active != staff.active()) {
            if (active) {
                staffRepository.reactivate(staffId);
            } else {
                // 직원 행을 바꾼 뒤 맡은 예약을 담당 미정으로 (POL-RSV-020, #633). 예약 쓰기 잠금은 위에서 먼저 잡았다
                staffRepository.deactivate(staffId, clock.now());
                events.publishEvent(new StaffDeactivatedEvent(staffId));
                endSessions = true;
            }
        }
        if (endSessions) {
            sessionTerminator.terminateAll(staffId);
        }
    }

    /**
     * 비밀번호 초기화 (FR-ADM-007, POL-ACC-010, #183). 새 임시 비밀번호를 만들어 해시만 저장하고,
     * 다음 로그인 때 새 비밀번호를 정하게 표시한 뒤, 그 직원이 로그인해 둔 세션을 모두 지운다 (11/25 회의 R5).
     * 임시 비밀번호는 이 반환값에서 한 번만 돌려준다. 없는 직원은 404 NOT_FOUND.
     */
    @Transactional
    public String resetPassword(Long staffId) {
        staffRepository.findById(staffId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        rejectSelf(staffId);
        String tempPassword = PasswordRule.newTemporaryPassword();
        staffRepository.updatePassword(staffId, passwordEncoder.encode(tempPassword), true);
        sessionTerminator.terminateAll(staffId);
        return tempPassword;
    }
}
