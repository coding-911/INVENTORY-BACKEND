package kr.co.unipoint.asset.importing.infrastructure.storage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Optional;
import kr.co.unipoint.asset.importing.application.AttachmentStorage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/**
 * 서버 디스크 저장(#104, API 명세서 1.15). 최상위 폴더는 설정 {@code asset.attachment.root}. 경로는 DB의 위치 키로만 만들고 요청 값으로 만들지 않는다.
 * 확정한 파일은 읽기 전용(0440, POSIX 디스크일 때)으로 두고 덮어쓰거나 지우지 않는다.
 */
@Component
class DiskAttachmentStorage implements AttachmentStorage {

    private final Path root;

    DiskAttachmentStorage(@Value("${asset.attachment.root}") String root) {
        this.root = Path.of(root).toAbsolutePath().normalize();
    }

    @Override
    public void store(String storageKey, byte[] content) {
        Path target = resolve(storageKey);
        try {
            Files.createDirectories(target.getParent());
            if (Files.exists(target)) {
                // 위치 키는 새 첨부 id로 만들어 겹칠 수 없다. 그래도 있으면 영구 보관 파일을 덮어쓰지 않는다.
                throw new IOException("이미 있는 파일");
            }
            Path temp = Files.createTempFile(target.getParent(), ".upload-", ".tmp");
            try {
                Files.write(temp, content);
                if (posix()) {
                    Files.setPosixFilePermissions(temp, PosixFilePermissions.fromString("r--r-----"));
                }
                // 같은 폴더 안 이름 바꾸기라 원자적이다. 다 쓴 파일만 위치 키 이름으로 보인다.
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("첨부 파일을 쓰지 못했습니다: " + storageKey, e);
        }
    }

    @Override
    public Optional<Resource> open(String storageKey) {
        Path path = resolve(storageKey);
        return Files.isRegularFile(path) ? Optional.of(new FileSystemResource(path)) : Optional.empty();
    }

    @Override
    public void discard(String storageKey) {
        try {
            Files.deleteIfExists(resolve(storageKey));
        } catch (IOException e) {
            throw new UncheckedIOException("첨부 파일을 지우지 못했습니다: " + storageKey, e);
        }
    }

    private Path resolve(String storageKey) {
        Path path = root.resolve(storageKey).normalize();
        if (!path.startsWith(root)) {
            throw new IllegalArgumentException("최상위 폴더 밖 경로: " + storageKey);
        }
        return path;
    }

    private static boolean posix() {
        return FileSystems.getDefault().supportedFileAttributeViews().contains("posix");
    }
}
