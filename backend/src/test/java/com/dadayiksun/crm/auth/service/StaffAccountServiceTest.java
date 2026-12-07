package com.dadayiksun.crm.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import com.dadayiksun.crm.auth.domain.PasswordRule;
import com.dadayiksun.crm.auth.domain.Role;
import com.dadayiksun.crm.auth.domain.Staff;
import com.dadayiksun.crm.auth.repository.StaffRepository;
import com.dadayiksun.crm.common.audit.CurrentStaffAuditor;
import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.time.KstClock;

/** 직원 관리 저장 규칙 (FR-ADM-001, POL-ACC-004 · 010, 11/25 회의 R5). */
class StaffAccountServiceTest {

    private final StaffRepository repo = mock(StaffRepository.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    private final StaffSessionTerminator terminator = mock(StaffSessionTerminator.class);
    private final KstClock clock = new KstClock(Clock.fixed(Instant.parse("2026-11-27T00:00:00Z"), ZoneId.of("UTC")));
    private final CurrentStaffAuditor current = mock(CurrentStaffAuditor.class);
    private final java.util.List<Object> published = new java.util.ArrayList<>();
    private final StaffAccountService service = new StaffAccountService(repo, encoder, terminator, clock, current, published::add);

    @BeforeEach
    void 로그인한_관리자는_1번() {
        when(current.getCurrentAuditor()).thenReturn(Optional.of(1L));
    }

    private static Staff desk(boolean active) {
        return new Staff(7L, "desk02", "hash", "새 데스크", Role.DESK, active, false);
    }

    @Test
    void 추가하면_임시_비밀번호를_한_번_돌려주고_DB에는_해시만_넣는다() {
        when(repo.existsByLoginId("desk02")).thenReturn(false);
        when(repo.insert(eq("desk02"), anyString(), eq("새 데스크"), eq(Role.DESK))).thenReturn(7L);

        StaffAccountService.Created created = service.create(" desk02 ", "새 데스크", Role.DESK);

        ArgumentCaptor<String> hash = ArgumentCaptor.forClass(String.class);
        verify(repo).insert(eq("desk02"), hash.capture(), eq("새 데스크"), eq(Role.DESK));
        assertThat(created.staffId()).isEqualTo(7L);
        assertThat(PasswordRule.isValid(created.tempPassword())).isTrue();
        assertThat(hash.getValue()).isNotEqualTo(created.tempPassword());
        assertThat(encoder.matches(created.tempPassword(), hash.getValue())).isTrue();
    }

    @Test
    void 같은_아이디면_409_LOGIN_ID_TAKEN() {
        when(repo.existsByLoginId("desk02")).thenReturn(true);
        assertThatThrownBy(() -> service.create("desk02", "새 데스크", Role.DESK))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo(ErrorCode.LOGIN_ID_TAKEN));
        verify(repo, never()).insert(anyString(), anyString(), anyString(), any());
    }

    @Test
    void 비활성화하면_지우지_않고_세션을_모두_지운다() {
        when(repo.findById(7L)).thenReturn(Optional.of(desk(true)));
        service.update(7L, null, false);
        verify(repo).deactivate(7L, LocalDateTime.of(2026, 11, 27, 9, 0));
        verify(terminator).terminateAll(7L);
        // 맡은 예약을 담당 미정으로 돌리게 알린다 (POL-RSV-020, #633)
        org.assertj.core.api.Assertions.assertThat(published).containsExactly(
                new com.dadayiksun.crm.auth.domain.StaffDeactivatingEvent(7L), new com.dadayiksun.crm.auth.domain.StaffDeactivatedEvent(7L));
    }

    @Test
    void 비활성화는_직전_이벤트_직원_행_비활성화됨_이벤트_순서다_PR654() {
        // 잠금 순서 설정 행(직전 이벤트) → 직원 행 → 예약 행(비활성화됨 이벤트): 예약 저장 · 방문 저장과 교착하지 않는다
        org.springframework.context.ApplicationEventPublisher events = org.mockito.Mockito.mock(org.springframework.context.ApplicationEventPublisher.class);
        StaffAccountService ordered = new StaffAccountService(repo, encoder, terminator, clock, current, events);
        when(repo.findById(7L)).thenReturn(Optional.of(desk(true)));
        ordered.update(7L, null, false);
        org.mockito.InOrder order = org.mockito.Mockito.inOrder(events, repo);
        order.verify(events).publishEvent(new com.dadayiksun.crm.auth.domain.StaffDeactivatingEvent(7L));
        order.verify(repo).deactivate(7L, LocalDateTime.of(2026, 11, 27, 9, 0));
        order.verify(events).publishEvent(new com.dadayiksun.crm.auth.domain.StaffDeactivatedEvent(7L));
    }

    @Test
    void 역할과_비활성화를_함께_받아도_직전_이벤트를_역할_UPDATE보다_먼저_낸다_PR654() {
        org.springframework.context.ApplicationEventPublisher events = org.mockito.Mockito.mock(org.springframework.context.ApplicationEventPublisher.class);
        StaffAccountService ordered = new StaffAccountService(repo, encoder, terminator, clock, current, events);
        when(repo.findById(7L)).thenReturn(Optional.of(desk(true)));
        ordered.update(7L, Role.GROOMER, false);
        org.mockito.InOrder order = org.mockito.Mockito.inOrder(events, repo);
        order.verify(events).publishEvent(new com.dadayiksun.crm.auth.domain.StaffDeactivatingEvent(7L));
        order.verify(repo).updateRole(7L, Role.GROOMER);
        order.verify(repo).deactivate(7L, LocalDateTime.of(2026, 11, 27, 9, 0));
        order.verify(events).publishEvent(new com.dadayiksun.crm.auth.domain.StaffDeactivatedEvent(7L));
    }

    @Test
    void 역할을_바꾸면_옛_역할_세션을_지운다() {
        when(repo.findById(7L)).thenReturn(Optional.of(desk(true)));
        service.update(7L, Role.GROOMER, null);
        verify(repo).updateRole(7L, Role.GROOMER);
        verify(terminator).terminateAll(7L);
    }

    @Test
    void 바뀌는_것이_없으면_세션을_지우지_않는다() {
        when(repo.findById(7L)).thenReturn(Optional.of(desk(true)));
        service.update(7L, Role.DESK, true);
        verify(repo, never()).updateRole(any(), any());
        verify(terminator, never()).terminateAll(any());
    }

    @Test
    void 비활성_직원을_다시_사용으로() {
        when(repo.findById(7L)).thenReturn(Optional.of(desk(false)));
        service.update(7L, null, true);
        verify(repo).reactivate(7L);
        verify(terminator, never()).terminateAll(any());
    }

    @Test
    void 없는_직원은_404() {
        when(repo.findById(99L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.update(99L, null, false))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    void 비밀번호를_초기화하면_새_임시_비밀번호_해시를_저장하고_다음_로그인때_바꾸게_하고_세션을_지운다() {
        when(repo.findById(7L)).thenReturn(Optional.of(desk(true)));

        String temp = service.resetPassword(7L);

        ArgumentCaptor<String> hash = ArgumentCaptor.forClass(String.class);
        verify(repo).updatePassword(eq(7L), hash.capture(), eq(true));
        assertThat(PasswordRule.isValid(temp)).isTrue();
        assertThat(encoder.matches(temp, hash.getValue())).isTrue();
        verify(terminator).terminateAll(7L);
    }

    @Test
    void 없는_직원의_비밀번호_초기화는_404() {
        when(repo.findById(99L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.resetPassword(99L))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).code()).isEqualTo(ErrorCode.NOT_FOUND);
        verify(repo, never()).updatePassword(any(), anyString(), eq(true));
        verify(terminator, never()).terminateAll(99L);
    }

    @Test
    void 관리자_본인은_비활성화_역할_변경_비밀번호_초기화를_서버가_403으로_막는다() {
        Staff me = new Staff(1L, "admin", "hash", "관리자", Role.ADMIN, true, false);
        when(repo.findById(1L)).thenReturn(Optional.of(me));

        assertThatThrownBy(() -> service.update(1L, null, false)).isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo(ErrorCode.FORBIDDEN));
        assertThatThrownBy(() -> service.update(1L, Role.DESK, null)).isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo(ErrorCode.FORBIDDEN));
        assertThatThrownBy(() -> service.resetPassword(1L)).isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo(ErrorCode.FORBIDDEN));

        verify(repo, never()).deactivate(anyLong(), any());
        verify(repo, never()).updateRole(anyLong(), any());
        verify(repo, never()).updatePassword(anyLong(), anyString(), anyBoolean());
        verify(terminator, never()).terminateAll(anyLong());
    }

    @Test
    void 다른_직원은_그대로_고칠_수_있다() {
        when(repo.findById(7L)).thenReturn(Optional.of(desk(true)));
        service.update(7L, Role.GROOMER, false);
        assertThat(service.resetPassword(7L)).isNotBlank();
        verify(repo).updateRole(7L, Role.GROOMER);
    }
}
