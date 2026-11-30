package com.dadayiksun.crm.contact.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.dadayiksun.crm.common.audit.RuleChangeLogWriter;
import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.response.ErrorResponse;
import com.dadayiksun.crm.common.setting.SettingKey;
import com.dadayiksun.crm.common.setting.SettingService;
import com.dadayiksun.crm.contact.dto.HospitalInfo;

/**
 * B-04 병원 이름 · 전화번호 (계약 C18, FR-ADM-008, POL-RPT-001, DB 4-8, #180). 문자 {병원 이름} · {병원 전화번호}와 리포트가 같은 값을 쓴다.
 * 주인은 contact (API 설계 3-10 '문자 문구 · 병원 정보 · 문구 검사 → contact', R4). 이 밖의 병원 설정은 두지 않는다 (C1).
 *
 * <ul>
 *   <li>전화번호는 하이픈 · 띄어쓰기를 지우고 숫자만 저장한다 (API 설계 1-4, DB 4-8). 숫자가 아닌 글자가 있으면 400</li>
 *   <li>바뀐 키만 {@code change_log}에 RULE_CHANGE(SETTING / HOSPITAL_NAME · HOSPITAL_PHONE)로 남긴다 (FR-ADM-006, API 설계 3-10)</li>
 * </ul>
 */
@Service
@Transactional
public class HospitalInfoService {

    /** 컬럼 길이 (DB 4-8 setting_value VARCHAR(100)) */
    static final int VALUE_MAX = 100;
    private static final Pattern SEPARATORS = Pattern.compile("[-\\s]");
    private static final Pattern DIGITS = Pattern.compile("^[0-9]+$");

    private final SettingService settings;
    private final RuleChangeLogWriter changeLog;

    public HospitalInfoService(SettingService settings, RuleChangeLogWriter changeLog) {
        this.settings = settings;
        this.changeLog = changeLog;
    }

    @Transactional(readOnly = true)
    public HospitalInfo get() {
        return new HospitalInfo(settings.getString(SettingKey.HOSPITAL_NAME), settings.getString(SettingKey.HOSPITAL_PHONE));
    }

    public HospitalInfo save(HospitalInfo input) {
        HospitalInfo next = validate(input);
        // 동시에 저장해도 이력의 이전 값과 실제 저장 값이 어긋나지 않게, 읽기 전에 두 행을 잠근다 (PR #313 리뷰)
        settings.lockForUpdate(SettingKey.HOSPITAL_NAME);
        settings.lockForUpdate(SettingKey.HOSPITAL_PHONE);
        HospitalInfo before = get();
        update(SettingKey.HOSPITAL_NAME, before.name(), next.name());
        update(SettingKey.HOSPITAL_PHONE, before.phone(), next.phone());
        return next;
    }

    private void update(String key, String before, String after) {
        if (changeLog.log("SETTING", key, Map.of("value", before), Map.of("value", after))) {
            settings.updateString(key, after, changeLog.currentStaffId());
        }
    }

    /** 이름은 앞뒤 공백을 지우고, 번호는 숫자만 남긴다. 비면 '{항목}을(를) 입력해 주세요.', 형식 · 길이가 틀리면 공통 문구 (정책 4-2) */
    static HospitalInfo validate(HospitalInfo input) {
        String name = input == null || input.name() == null ? "" : input.name().strip();
        String phone = input == null || input.phone() == null ? "" : SEPARATORS.matcher(input.phone()).replaceAll("");
        List<ErrorResponse.FieldError> errors = new ArrayList<>();
        if (name.isEmpty()) {
            errors.add(new ErrorResponse.FieldError("name", ErrorCode.required("병원 이름")));
        } else if (name.codePointCount(0, name.length()) > VALUE_MAX) {
            errors.add(new ErrorResponse.FieldError("name", ErrorCode.VALIDATION_FALLBACK_MESSAGE));
        }
        if (phone.isEmpty()) {
            errors.add(new ErrorResponse.FieldError("phone", ErrorCode.required("병원 전화번호")));
        } else if (!DIGITS.matcher(phone).matches() || phone.length() > VALUE_MAX) {
            errors.add(new ErrorResponse.FieldError("phone", ErrorCode.VALIDATION_FALLBACK_MESSAGE));
        }
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, errors.get(0).message(), List.copyOf(errors));
        }
        return new HospitalInfo(name, phone);
    }
}
