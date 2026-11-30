package com.dadayiksun.crm.customer.service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.unit.DataSize;
import org.springframework.web.multipart.MultipartFile;

import com.dadayiksun.crm.common.error.ApiException;
import com.dadayiksun.crm.common.error.ErrorCode;
import com.dadayiksun.crm.common.response.ErrorResponse;
import com.dadayiksun.crm.customer.domain.Pet;
import com.dadayiksun.crm.customer.repository.PetRepository;

/**
 * {@code POST /api/pets/{id}/photo} 아이 사진 올리기 · {@code GET /api/pets/{id}/photo} 내려 주기 (#169, FR-CUS-004, POL-REG-007).
 *
 * <p>파일은 설정 {@code crm.photo.dir} 폴더(배포는 Railway 볼륨)에 두고 {@code pet.photo_url}에는 파일 이름만 둔다 (K11, API 설계 7장 16번).
 * 파일 이름은 서버가 새로 만든다({@code {petId}-{UUID}.jpg|png}). 사용자 파일 이름 · 경로는 저장에 쓰지 않는다.
 * 보호자가 거절하면 올리지 않을 뿐이다 (POL-REG-007, 사진 칸은 NULL).
 * 역할은 RoleAccessRules 기본 규칙이 건다: 올리기 · 내려 주기 모두 관리자 · 데스크만, 미용사 403 (POL-ACC-011).
 * 아이 프로필 수정과 같게 무지개다리 아이도 막지 않는다 (문서에 따로 없음). 예정일과 무관해 이벤트를 내지 않는다.
 */
@Service
public class PetPhotoService {

    private static final Logger log = LoggerFactory.getLogger(PetPhotoService.class);

    // 허용 형식 JPG · PNG만 (POL-REG-007 고정값, 6장 아이 사진. SVG 등 스크립트를 담을 수 있는 형식은 받지 않는다)
    private static final Map<String, String> TYPES = Map.of("jpg", "image/jpeg", "jpeg", "image/jpeg", "png",
            "image/png");
    private static final byte[] JPEG_MAGIC = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] PNG_MAGIC = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};

    private final PetRepository pets;
    private final TransactionTemplate tx;
    private final Path dir;
    private final long maxBytes;

    /** 크기 상한은 multipart 설정과 같은 값을 쓴다 (application.yml, POL-REG-007 5MB). */
    public PetPhotoService(PetRepository pets, TransactionTemplate tx, @Value("${crm.photo.dir}") String dir,
            @Value("${spring.servlet.multipart.max-file-size}") DataSize maxSize) {
        this.pets = pets;
        this.tx = tx;
        this.dir = Path.of(dir).toAbsolutePath().normalize();
        this.maxBytes = maxSize.toBytes();
    }

    /** 사진 주소. 파일이 바뀌면 주소도 바뀌어 화면이 옛 사진을 붙잡지 않는다. */
    public static String urlOf(Long petId, String storedName) {
        return storedName == null ? null : "/api/pets/" + petId + "/photo?v=" + storedName;
    }

    public String upload(Long petId, MultipartFile file) {
        if (!pets.existsById(petId)) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }
        String ext = validate(file);
        byte[] bytes = bytesOf(file);
        String name = petId + "-" + UUID.randomUUID() + "." + ext;
        Path target = dir.resolve(name);
        try {
            Files.createDirectories(dir);
            Files.write(target, bytes, StandardOpenOption.CREATE_NEW);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String old;
        try {
            old = tx.execute(s -> {
                Pet pet = pets.findById(petId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
                String before = pet.getPhotoUrl();
                pet.changePhoto(name);
                return before;
            });
        } catch (RuntimeException e) {
            deleteQuietly(name);
            throw e;
        }
        // shortcut: 같은 아이에 동시에 두 장을 올리면 진 쪽 파일이 남을 수 있다. 정리 작업이 필요해지면 그때 더한다
        if (old != null && !old.equals(name)) {
            deleteQuietly(old);
        }
        return urlOf(petId, name);
    }

    public record Photo(byte[] bytes, String contentType) {
    }

    /** 사진이 없는 아이 · 없는 아이 · 파일이 사라진 경우 모두 404 NOT_FOUND. */
    public Photo read(Long petId) {
        String name = pets.findById(petId).map(Pet::getPhotoUrl)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        if (name == null) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }
        Path file = resolve(name);
        String type = file == null ? null : TYPES.get(extension(name));
        if (type == null || !Files.isRegularFile(file)) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }
        try {
            return new Photo(Files.readAllBytes(file), type);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 확장자 · 선언된 형식 · 파일 앞 바이트 · 실제 이미지 머리(가로 · 세로)를 모두 본다. 통과하면 저장할 확장자. */
    String validate(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw ApiException.required("file", "사진");
        }
        if (file.getSize() > maxBytes) {
            throw invalid();
        }
        String ext = extension(file.getOriginalFilename());
        String type = TYPES.get(ext);
        String declared = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
        if (type == null || !declared.equals(type)) {
            throw invalid();
        }
        byte[] bytes = bytesOf(file);
        boolean png = type.equals("image/png");
        if (!startsWith(bytes, png ? PNG_MAGIC : JPEG_MAGIC) || !isImage(bytes, png ? "png" : "jpeg")) {
            throw invalid();
        }
        return png ? "png" : "jpg";
    }

    private static boolean isImage(byte[] bytes, String format) {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                return false;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in);
                return reader.getFormatName().equalsIgnoreCase(format) && reader.getWidth(0) > 0
                        && reader.getHeight(0) > 0;
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private static boolean startsWith(byte[] bytes, byte[] magic) {
        if (bytes.length < magic.length) {
            return false;
        }
        for (int i = 0; i < magic.length; i++) {
            if (bytes[i] != magic[i]) {
                return false;
            }
        }
        return true;
    }

    private static String extension(String fileName) {
        if (fileName == null) {
            return "";
        }
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static byte[] bytesOf(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 저장 폴더 밖을 가리키는 이름은 null (DB 값이 바뀌어도 폴더 밖 파일을 읽거나 지우지 않는다). */
    private Path resolve(String name) {
        Path p = dir.resolve(name).normalize();
        return p.getParent() != null && p.getParent().equals(dir) ? p : null;
    }

    private void deleteQuietly(String name) {
        Path p = resolve(name);
        if (p == null) {
            return;
        }
        try {
            Files.deleteIfExists(p);
        } catch (IOException e) {
            log.warn("사진 파일을 지우지 못함: {}", name, e);
        }
    }

    private static ApiException invalid() {
        return new ApiException(ErrorCode.VALIDATION_FAILED, ErrorCode.VALIDATION_FALLBACK_MESSAGE,
                List.of(new ErrorResponse.FieldError("file", ErrorCode.VALIDATION_FALLBACK_MESSAGE)));
    }
}
