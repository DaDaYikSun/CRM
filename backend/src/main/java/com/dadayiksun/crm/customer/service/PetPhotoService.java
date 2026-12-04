package com.dadayiksun.crm.customer.service;

import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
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

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;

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
    // 한 변 상한 (POL-REG-007 고정값, 정책 6장 '아이 사진', #328). 압축을 풀면 메모리를 크게 쓰는 이미지를 막는다
    static final int MAX_SIDE = 8000;
    private static final float JPEG_QUALITY = 0.9f;

    // 사진이 안 올라갈 때 이유별 안내 (정책 4-2 '사진 형식 오류 · 용량 초과 · 크기 초과 · 파일을 읽지 못함', #405)
    static final String FORMAT_MESSAGE = "JPG 또는 PNG 사진만 올릴 수 있습니다.";
    static final String SIZE_MESSAGE = "사진은 50MB까지 올릴 수 있습니다.";
    static final String PIXEL_MESSAGE = "사진의 가로 · 세로는 8000px까지 올릴 수 있습니다.";
    static final String UNREADABLE_MESSAGE = "사진 파일을 읽지 못했습니다. 다른 사진을 골라 주세요.";

    private final PetRepository pets;
    private final TransactionTemplate tx;
    private final Path dir;
    private final long maxBytes;

    /**
     * 용량 상한 50MB (POL-REG-007 고정값, #405). multipart 상한(application.yml)은 이보다 조금 크게 둬서,
     * 50MB를 조금 넘는 사진도 여기까지 와 '사진 용량 초과' 문구를 받게 한다. 테스트는 작은 값을 넣는다
     */
    public PetPhotoService(PetRepository pets, TransactionTemplate tx, @Value("${crm.photo.dir}") String dir,
            @Value("${crm.photo.max-size:50MB}") DataSize maxSize) {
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
        byte[] bytes = stripMetadata(bytesOf(file), ext);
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
                Pet pet = pets.findLockedById(petId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
                String before = pet.getPhotoUrl();
                pet.changePhoto(name);
                return before;
            });
        } catch (RuntimeException e) {
            deleteQuietly(name);
            throw e;
        }
        // 아이 행을 잠그고 바꾸므로 겹친 올리기 · 지우기도 커밋된 옛 이름을 차례로 받는다 (PR #531 리뷰)
        if (old != null && !old.equals(name)) {
            deleteQuietly(old);
        }
        return urlOf(petId, name);
    }

    /**
     * 사진만 지운다 (POL-REG-007 [제안], FR-CUS-012, #333): DB 칸을 비우고 파일도 지운다. 되돌릴 수 없다.
     * 사진이 없으면 아무것도 하지 않는다 (두 번 눌러도 같은 결과). 없는 아이는 404.
     * 아이 행을 잠근 채 파일을 먼저 지운다 (PR #531 리뷰): 파일을 못 지우면 예외로 DB도 되돌려 이름이 남고 다시 지울 수 있다.
     * 파일을 지운 뒤 커밋이 실패하면 DB에 이름만 남는데, 받기는 404이고 다시 지우면 끝난다.
     */
    public void delete(Long petId) {
        tx.executeWithoutResult(s -> {
            Pet pet = pets.findLockedById(petId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
            String old = pet.getPhotoUrl();
            if (old == null) {
                return;
            }
            Path file = resolve(old);
            if (file != null) {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
            pet.changePhoto(null);
        });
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

    /** 확장자 · 선언된 형식 · 파일 앞 바이트 · 실제 이미지 머리(가로 · 세로, 한 변 상한)를 모두 본다. 통과하면 저장할 확장자. */
    String validate(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw ApiException.required("file", "사진");
        }
        if (file.getSize() > maxBytes) {
            throw invalid(SIZE_MESSAGE);
        }
        String ext = extension(file.getOriginalFilename());
        String type = TYPES.get(ext);
        String declared = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
        if (type == null || !declared.equals(type)) {
            throw invalid(FORMAT_MESSAGE);
        }
        byte[] bytes = bytesOf(file);
        boolean png = type.equals("image/png");
        if (!startsWith(bytes, png ? PNG_MAGIC : JPEG_MAGIC)) {
            throw invalid(FORMAT_MESSAGE); // 확장자만 jpg · png이고 내용은 다른 형식 (예: 이름을 바꾼 HEIC)
        }
        checkImage(bytes, png ? "png" : "jpeg");
        return png ? "png" : "jpg";
    }

    /** 이미지 머리만 읽어 형식 · 가로 · 세로를 본다. 픽셀은 상한을 통과한 뒤에만 푼다. 틀리면 이유별 400 (#405) */
    private static void checkImage(byte[] bytes, String format) {
        int w;
        int h;
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                throw invalid(UNREADABLE_MESSAGE);
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in);
                if (!reader.getFormatName().equalsIgnoreCase(format)) {
                    throw invalid(FORMAT_MESSAGE);
                }
                w = reader.getWidth(0);
                h = reader.getHeight(0);
            } finally {
                reader.dispose();
            }
        } catch (ApiException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw invalid(UNREADABLE_MESSAGE);
        }
        if (w <= 0 || h <= 0) {
            throw invalid(UNREADABLE_MESSAGE);
        }
        if (w > MAX_SIDE || h > MAX_SIDE) {
            throw invalid(PIXEL_MESSAGE);
        }
    }

    /**
     * 픽셀만 다시 인코딩해 EXIF(위치 정보 등) · PNG 글 조각 같은 사진 정보를 뗀다 (POL-REG-007, #328).
     * JPEG의 EXIF 방향값은 지우기 전에 픽셀에 반영해 휴대폰 세로 사진이 눕지 않게 한다.
     * shortcut: 한 변 8000px 사진 한 장이 JPEG는 약 450MB(푼 그림 192MB + 돌린 그림 256MB), 16비트 PNG는 약 512MB를 쓴다.
     * 동시에 여러 장이 몰려 메모리가 모자라면 한 번에 한 장씩 막는다 (배포 힙 크기는 #334)
     */
    static byte[] stripMetadata(byte[] bytes, String ext) {
        try {
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
            if (img == null) {
                throw invalid(UNREADABLE_MESSAGE); // 머리는 읽혔지만 픽셀을 못 푸는 파일 (예: CMYK JPEG)
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (ext.equals("png")) {
                ImageIO.write(img, "png", out);
                return out.toByteArray();
            }
            img = orient(img, jpegOrientation(bytes));
            ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
            try (ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
                writer.setOutput(ios);
                ImageWriteParam param = writer.getDefaultWriteParam();
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(JPEG_QUALITY);
                writer.write(null, new IIOImage(img, null, null), param);
            } finally {
                writer.dispose();
            }
            return out.toByteArray();
        } catch (IOException | RuntimeException e) {
            throw invalid(UNREADABLE_MESSAGE); // 머리는 멀쩡하고 픽셀이 깨진 파일(잘린 데이터 · 깨진 ICC 등)도 500이 아니라 400 (checkImage와 같음)
        }
    }

    /** JPEG APP1 EXIF의 방향값(0x0112). 없거나 읽지 못하면 1(그대로). */
    static int jpegOrientation(byte[] b) {
        int i = 2;
        while (i + 4 <= b.length && (b[i] & 0xFF) == 0xFF) {
            int marker = b[i + 1] & 0xFF;
            int len = u16(b, i + 2, false);
            if (marker == 0xDA || len < 2) {
                break; // 픽셀 시작 (SOS) 뒤에는 EXIF가 없다
            }
            int seg = i + 4;
            if (marker == 0xE1 && seg + 14 <= b.length && b[seg] == 'E' && b[seg + 1] == 'x' && b[seg + 2] == 'i'
                    && b[seg + 3] == 'f') {
                int tiff = seg + 6;
                boolean le = b[tiff] == 'I';
                long ifdAt = tiff + u32(b, tiff + 4, le); // long: 큰 오프셋이 int로 넘치지 않게
                if (ifdAt + 2 > Math.min(b.length, (long) i + 2 + len)) {
                    return 1;
                }
                int ifd = (int) ifdAt;
                int count = u16(b, ifd, le);
                for (int k = 0; k < count; k++) {
                    int entry = ifd + 2 + k * 12;
                    if (entry + 12 > b.length) {
                        return 1;
                    }
                    if (u16(b, entry, le) == 0x0112) {
                        return u16(b, entry + 8, le);
                    }
                }
                return 1;
            }
            i += 2 + len;
        }
        return 1;
    }

    /** EXIF 방향값(1~8)대로 픽셀을 돌리거나 뒤집는다. x' = m00·x + m01·y + m02, y' = m10·x + m11·y + m12 */
    static BufferedImage orient(BufferedImage img, int orientation) {
        int w = img.getWidth();
        int h = img.getHeight();
        AffineTransform t = switch (orientation) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0); // 좌우 뒤집기
            case 3 -> new AffineTransform(-1, 0, 0, -1, w, h); // 180도
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, h); // 위아래 뒤집기
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0); // 대각선 뒤집기
            case 6 -> new AffineTransform(0, 1, -1, 0, h, 0); // 시계 방향 90도
            case 7 -> new AffineTransform(0, -1, -1, 0, h, w); // 반대 대각선 뒤집기
            case 8 -> new AffineTransform(0, -1, 1, 0, 0, w); // 시계 방향 270도
            default -> null;
        };
        if (t == null) {
            return img;
        }
        boolean swap = orientation >= 5;
        BufferedImage dst = new BufferedImage(swap ? h : w, swap ? w : h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = dst.createGraphics();
        try {
            g.drawImage(img, t, null);
        } finally {
            g.dispose();
        }
        return dst;
    }

    private static int u16(byte[] b, int i, boolean le) {
        return le ? (b[i] & 0xFF) | (b[i + 1] & 0xFF) << 8 : (b[i] & 0xFF) << 8 | (b[i + 1] & 0xFF);
    }

    private static long u32(byte[] b, int i, boolean le) {
        return le ? (long) u16(b, i, true) | (long) u16(b, i + 2, true) << 16
                : (long) u16(b, i, false) << 16 | u16(b, i + 2, false);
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

    /** 사진 칸(file)의 400 VALIDATION_FAILED. 문구는 이유별 (정책 4-2, #405) */
    private static ApiException invalid(String message) {
        return new ApiException(ErrorCode.VALIDATION_FAILED, message,
                List.of(new ErrorResponse.FieldError("file", message)));
    }
}
