package com.dadayiksun.crm.customer.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * 배포(prod) 프로필에서 사진 폴더를 켤 때 확인한다 (#316, K1 · K11, POL-REG-007, API 설계 7장 16번).
 *
 * <p>배포에서 {@code PHOTO_DIR}(Railway 볼륨 경로)을 빠뜨리면 컨테이너 안 폴더에 사진이 쌓여 다시 배포할 때 사라진다.
 * 그래서 prod에서는 {@code application-prod.yml}이 기본값을 비우고, 이 클래스가 아래 중 하나면 시작을 막는다.
 * <ul>
 * <li>값이 비었다 ({@code PHOTO_DIR} 없음)</li>
 * <li>절대 경로가 아니다 (볼륨 마운트 경로는 절대 경로다)</li>
 * <li>폴더가 없거나 폴더가 아니다 (볼륨이 붙지 않았다. 일부러 만들지 않는다)</li>
 * <li>폴더에 파일을 쓸 수 없다</li>
 * </ul>
 * local · demo · 테스트는 이 빈이 없어 지금처럼 기본 폴더({@code ./data/photos})로 뜬다.
 */
@Component
@Profile("prod")
public class PhotoDirGuard {

    private static final Logger log = LoggerFactory.getLogger(PhotoDirGuard.class);

    static final String HINT = " 배포 체크리스트: backend/README.md '배포 체크리스트'";

    public PhotoDirGuard(@Value("${crm.photo.dir:}") String dir) {
        Path checked = check(dir);
        log.info("사진 폴더 확인 완료: {}", checked);
    }

    /** 확인한 폴더를 돌려준다. 쓸 수 없으면 이유를 적은 {@link IllegalStateException}으로 시작을 멈춘다. */
    static Path check(String dir) {
        if (dir == null || dir.isBlank()) {
            throw new IllegalStateException(
                    "배포(prod) 프로필에는 사진 폴더 PHOTO_DIR이 필요합니다. Railway 볼륨 마운트 경로를 PHOTO_DIR에 넣어 주세요." + HINT);
        }
        Path path;
        try {
            path = Paths.get(dir); // 다듬지 않는다: PetPhotoService가 원문 그대로 Path.of(dir)로 저장하므로 같은 경로를 본다 (PR #371 리뷰)
        } catch (RuntimeException e) {
            throw new IllegalStateException("PHOTO_DIR 값이 올바른 경로가 아닙니다: '" + dir + "'." + HINT, e);
        }
        if (!path.isAbsolute()) {
            throw new IllegalStateException("PHOTO_DIR은 Railway 볼륨 마운트 절대 경로여야 합니다: '" + dir + "'"
                    + ". 상대 경로면 컨테이너 안에 저장돼 다시 배포할 때 사진이 사라집니다." + HINT);
        }
        path = path.normalize();
        if (!Files.isDirectory(path)) {
            throw new IllegalStateException("PHOTO_DIR 폴더가 없습니다: '" + path + "'"
                    + ". Railway 볼륨이 이 경로에 붙어 있는지 확인해 주세요." + HINT);
        }
        try {
            Path probe = Files.createTempFile(path, ".photo-dir-check-", ".tmp");
            Files.deleteIfExists(probe);
        } catch (IOException | SecurityException e) {
            throw new IllegalStateException("PHOTO_DIR 폴더에 파일을 쓸 수 없습니다: '" + path + "'"
                    + ". 볼륨 권한을 확인해 주세요." + HINT, e);
        }
        return path;
    }
}
