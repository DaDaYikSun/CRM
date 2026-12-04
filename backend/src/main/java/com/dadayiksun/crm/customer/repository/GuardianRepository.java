package com.dadayiksun.crm.customer.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

import com.dadayiksun.crm.customer.domain.Guardian;

/** 보호자 묶음 대표의 Repository (K16 ④). */
public interface GuardianRepository extends JpaRepository<Guardian, Long> {

    /** 같은 전화번호 보호자 (숫자만 비교, API 설계 1-4). 같은 번호가 여럿일 수 있다 (POL-REG-005). */
    List<Guardian> findByPhoneOrderByGuardianIdAsc(String phone);

    /**
     * 보호자 한 명을 잠그고 읽는다. 바뀐 칸만 저장하므로(@DynamicUpdate) 겹친 수정이 커밋된 값을 차례로 보고 고치게 한다.
     * 이름과 초성처럼 함께 바뀌는 칸이 어긋나지 않는다 (#570, PR #571 리뷰)
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from Guardian g where g.guardianId = :guardianId")
    Optional<Guardian> findLockedById(@Param("guardianId") Long guardianId);
}
