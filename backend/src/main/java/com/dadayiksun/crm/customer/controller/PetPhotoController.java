package com.dadayiksun.crm.customer.controller;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.dadayiksun.crm.common.response.ApiResponse;
import com.dadayiksun.crm.customer.service.PetPhotoService;

/**
 * 아이 사진 (#169, API 설계 3-3 {@code POST /api/pets/{id}/photo}, FR-CUS-004, POL-REG-007, K11).
 * 역할 403은 RoleAccessRules 기본 규칙(관리자 · 데스크만)이 건다 (API 설계 2장, POL-ACC-011).
 *
 * <p>{@code GET}은 API 설계 3-3 {@code GET /api/pets/{id}/photo} (#282). 사진은 정적 경로로 열지 않고 로그인한 직원(관리자 · 데스크)만 이 API로 받는다.
 */
@RestController
@RequestMapping("/api/pets")
public class PetPhotoController {

    public record PhotoResponse(String photoUrl) {
    }

    private final PetPhotoService photos;

    public PetPhotoController(PetPhotoService photos) {
        this.photos = photos;
    }

    /** {@code file}이 없으면 서비스가 "사진을(를) 입력해 주세요."로 답한다. */
    @PostMapping("/{petId}/photo")
    public ApiResponse<PhotoResponse> upload(@PathVariable("petId") Long petId,
            @RequestParam(name = "file", required = false) MultipartFile file) {
        return ApiResponse.of(new PhotoResponse(photos.upload(petId, file)));
    }

    /** 사진만 지우기 (#333). 미용사는 사진 API 전체가 403 (POL-ACC-011). 지운 뒤 photoUrl은 null */
    @DeleteMapping("/{petId}/photo")
    public ApiResponse<PhotoResponse> delete(@PathVariable("petId") Long petId) {
        photos.delete(petId);
        return ApiResponse.of(new PhotoResponse(null));
    }

    @GetMapping("/{petId}/photo")
    public ResponseEntity<byte[]> photo(@PathVariable("petId") Long petId) {
        PetPhotoService.Photo photo = photos.read(petId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(photo.contentType()))
                .header("Content-Disposition", "inline")
                .header("X-Content-Type-Options", "nosniff")
                .body(photo.bytes());
    }
}
