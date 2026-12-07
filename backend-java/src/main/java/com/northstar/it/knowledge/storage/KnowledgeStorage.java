package com.northstar.it.knowledge.storage;

import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.knowledge.config.KnowledgeProperties;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

/**
 * 知识文档落盘：扩展名白名单 + MIME + 文件头魔数 + 大小校验通过后才写盘。
 * 服务端文件名由 UUID 生成，存储路径不包含任何用户输入；先写临时文件再原子移动。
 */
@Component
public class KnowledgeStorage {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeStorage.class);

    private static final Map<String, String> EXTENSION_DOC_TYPES = Map.of(
            ".pdf", "PDF",
            ".docx", "DOCX",
            ".txt", "TXT",
            ".md", "MD");

    private static final Set<String> TEXT_DOC_TYPES = Set.of("TXT", "MD");
    private static final Set<String> ALLOWED_MIME_TYPES = Set.of(
            "application/pdf",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "text/plain",
            "text/markdown",
            "application/octet-stream");
    private static final String OCTET_STREAM = "application/octet-stream";
    private static final byte[] PDF_MAGIC = "%PDF-".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] DOCX_MAGIC = {0x50, 0x4B, 0x03, 0x04};
    private static final int HEADER_BYTES = 8192;
    private static final String STORAGE_SUB_DIR = "knowledge";
    private static final DateTimeFormatter MONTH_FORMATTER = DateTimeFormatter.ofPattern("yyyyMM");

    private final KnowledgeProperties properties;

    public KnowledgeStorage(KnowledgeProperties properties) {
        this.properties = properties;
    }

    /**
     * 校验并落盘，返回用于写库的元数据。校验失败不产生任何文件。
     */
    public StoredFile store(MultipartFile file) {
        if (file == null || file.isEmpty() || file.getSize() <= 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "上传文件为空");
        }
        String originalName = sanitizeOriginalName(file.getOriginalFilename());
        String docType = resolveDocType(originalName);
        String contentType = resolveContentType(file.getContentType(), docType);
        long maxBytes = properties.getMaxKnowledgeSize().toBytes();
        if (file.getSize() > maxBytes) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "文件大小超过上限 " + properties.getMaxKnowledgeSize().toMegabytes() + "MB");
        }

        String storedName = UUID.randomUUID() + extensionOf(originalName);
        Path dir = storageRoot().resolve(STORAGE_SUB_DIR).resolve(LocalDate.now().format(MONTH_FORMATTER));
        Path target = dir.resolve(storedName);
        try {
            Files.createDirectories(dir);
            String fileHash;
            try (InputStream in = new BufferedInputStream(file.getInputStream())) {
                byte[] header = in.readNBytes(HEADER_BYTES);
                validateMagic(docType, header);
                fileHash = writeAtomically(dir, target, header, in);
            }
            String storagePath = STORAGE_SUB_DIR + "/" + dir.getFileName() + "/" + storedName;
            return new StoredFile(originalName, storedName, storagePath, contentType, docType,
                    file.getSize(), fileHash);
        } catch (IOException ex) {
            log.error("知识文档保存失败 docType={}", docType, ex);
            throw new BizException(ErrorCode.INTERNAL_ERROR, "文件保存失败，请稍后重试");
        }
    }

    /**
     * 数据库保存的是相对路径，读取时统一拼接到存储根目录。
     */
    public Path resolvePath(String storagePath) {
        return storageRoot().resolve(storagePath).normalize();
    }

    private Path storageRoot() {
        return Path.of(properties.getRoot()).toAbsolutePath().normalize();
    }

    private String writeAtomically(Path dir, Path target, byte[] header, InputStream rest) throws IOException {
        MessageDigest digest = sha256();
        Path temp = Files.createTempFile(dir, "kb-", ".part");
        try {
            try (OutputStream fileOut = Files.newOutputStream(temp);
                    DigestOutputStream out = new DigestOutputStream(fileOut, digest)) {
                out.write(header);
                rest.transferTo(out);
            }
            moveAtomically(temp, target);
            return HexFormat.of().formatHex(digest.digest());
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private void moveAtomically(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 不可用", ex);
        }
    }

    /**
     * 只保留文件名本身，去掉浏览器或客户端可能带上的目录部分。
     */
    private String sanitizeOriginalName(String originalName) {
        if (originalName == null || originalName.isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "文件名不能为空");
        }
        String normalized = originalName.replace('\\', '/');
        String name = normalized.substring(normalized.lastIndexOf('/') + 1).trim();
        if (name.isEmpty() || ".".equals(name) || "..".equals(name)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "文件名不合法");
        }
        return name;
    }

    private String resolveDocType(String originalName) {
        String docType = EXTENSION_DOC_TYPES.get(extensionOf(originalName).toLowerCase());
        if (docType == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "仅支持 PDF/DOCX/TXT/MD 文件");
        }
        return docType;
    }

    private String extensionOf(String originalName) {
        int index = originalName.lastIndexOf('.');
        return index < 0 ? "" : originalName.substring(index);
    }

    /**
     * 浏览器上报的 MIME 不可靠，只做白名单一致性校验；txt/md 允许 application/octet-stream。
     */
    private String resolveContentType(String contentType, String docType) {
        String normalized = contentType == null || contentType.isBlank()
                ? OCTET_STREAM
                : contentType.trim().toLowerCase();
        if (!ALLOWED_MIME_TYPES.contains(normalized)
                || (OCTET_STREAM.equals(normalized) && !TEXT_DOC_TYPES.contains(docType))) {
            throw new BizException(ErrorCode.PARAM_INVALID, "文件类型不支持：" + normalized);
        }
        return normalized;
    }

    /**
     * 文件头校验：PDF 以 %PDF- 开头，DOCX 以 ZIP 头 PK\x03\x04 开头，TXT/MD 前 8KB 不得含 NUL。
     */
    private void validateMagic(String docType, byte[] header) {
        switch (docType) {
            case "PDF" -> {
                if (!startsWith(header, PDF_MAGIC)) {
                    throw new BizException(ErrorCode.PARAM_INVALID, "文件内容不是有效的 PDF");
                }
            }
            case "DOCX" -> {
                if (!startsWith(header, DOCX_MAGIC)) {
                    throw new BizException(ErrorCode.PARAM_INVALID, "文件内容不是有效的 DOCX");
                }
            }
            default -> {
                for (byte value : header) {
                    if (value == 0) {
                        throw new BizException(ErrorCode.PARAM_INVALID, "文件内容不是有效的文本文件");
                    }
                }
            }
        }
    }

    private boolean startsWith(byte[] header, byte[] prefix) {
        if (header.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (header[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    /**
     * 落盘结果：{@code storagePath} 为相对于存储根目录的路径。
     */
    public record StoredFile(
            String originalName,
            String storedName,
            String storagePath,
            String contentType,
            String docType,
            long fileSize,
            String fileHash) {
    }
}
