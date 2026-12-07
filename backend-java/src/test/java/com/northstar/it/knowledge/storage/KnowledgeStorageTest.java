package com.northstar.it.knowledge.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.knowledge.config.KnowledgeProperties;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.util.unit.DataSize;

class KnowledgeStorageTest {

    private static final String DOCX_MIME =
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

    @TempDir
    Path tempDir;

    private KnowledgeStorage storage;

    @BeforeEach
    void setUp() {
        KnowledgeProperties properties = new KnowledgeProperties();
        properties.setRoot(tempDir.toString());
        properties.setMaxKnowledgeSize(DataSize.ofKilobytes(1));
        storage = new KnowledgeStorage(properties);
    }

    @Test
    void rejectsUnknownExtensionWithoutWritingFile() throws IOException {
        MockMultipartFile file = new MockMultipartFile("file", "setup.exe", "application/pdf",
                "MZ binary".getBytes(StandardCharsets.UTF_8));

        assertParamInvalid(file);
        assertThat(countFiles(tempDir)).isZero();
    }

    @Test
    void rejectsPdfWithWrongMagicBytes() throws IOException {
        MockMultipartFile file = new MockMultipartFile("file", "vpn.pdf", "application/pdf",
                "not a real pdf".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> storage.store(file))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("PDF");
        assertThat(countFiles(tempDir)).isZero();
    }

    @Test
    void rejectsTextFileContainingNullByte() throws IOException {
        MockMultipartFile file = new MockMultipartFile("file", "notes.txt", "text/plain",
                new byte[] {'a', 0, 'b'});

        assertParamInvalid(file);
        assertThat(countFiles(tempDir)).isZero();
    }

    @Test
    void rejectsFileExceedingMaxSize() throws IOException {
        MockMultipartFile file = new MockMultipartFile("file", "big.md", "text/markdown",
                "k".repeat(4096).getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> storage.store(file))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("上限");
        assertThat(countFiles(tempDir)).isZero();
    }

    @Test
    void rejectsEmptyFile() throws IOException {
        MockMultipartFile file = new MockMultipartFile("file", "empty.md", "text/markdown", new byte[0]);

        assertThatThrownBy(() -> storage.store(file))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("为空");
        assertThat(countFiles(tempDir)).isZero();
    }

    @Test
    void storesMarkdownWithUuidNameAndSha256() throws IOException {
        byte[] content = "# VPN 指南\n检查客户端版本".getBytes(StandardCharsets.UTF_8);
        MockMultipartFile file = new MockMultipartFile("file", "..\\evil\\VPN 指南.md", "text/markdown",
                content);

        KnowledgeStorage.StoredFile stored = storage.store(file);

        assertThat(stored.docType()).isEqualTo("MD");
        assertThat(stored.originalName()).isEqualTo("VPN 指南.md");
        assertThat(stored.storedName()).matches("[0-9a-f\\-]{36}\\.md");
        assertThat(stored.storagePath()).matches("knowledge/\\d{6}/[0-9a-f\\-]{36}\\.md");
        assertThat(stored.fileSize()).isEqualTo(content.length);
        assertThat(stored.fileHash()).hasSize(64);
        Path onDisk = storage.resolvePath(stored.storagePath());
        assertThat(Files.readAllBytes(onDisk)).isEqualTo(content);
        assertThat(countFiles(tempDir)).isEqualTo(1);
    }

    @Test
    void storesDocxWhenZipHeaderMatches() throws IOException {
        byte[] content = {0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x00, 0x00};
        MockMultipartFile file = new MockMultipartFile("file", "guide.docx", DOCX_MIME, content);

        KnowledgeStorage.StoredFile stored = storage.store(file);

        assertThat(stored.docType()).isEqualTo("DOCX");
        assertThat(Files.exists(storage.resolvePath(stored.storagePath()))).isTrue();
    }

    private void assertParamInvalid(MockMultipartFile file) {
        assertThatThrownBy(() -> storage.store(file))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.PARAM_INVALID));
    }

    private long countFiles(Path root) throws IOException {
        if (!Files.exists(root)) {
            return 0;
        }
        try (Stream<Path> paths = Files.walk(root)) {
            return paths.filter(Files::isRegularFile).count();
        }
    }
}
