package com.northstar.it.ticket.storage;

import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.ticket.config.TicketAttachmentProperties;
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
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

/**
 * 工单附件落盘：扩展名白名单 + MIME 一致性 + 文件头魔数 + 大小校验全部通过后才写盘。
 * 服务端文件名由 UUID 生成，存储路径不包含任何用户输入；先写临时文件再原子移动。
 */
@Component
public class TicketAttachmentStorage {

    private static final Logger log = LoggerFactory.getLogger(TicketAttachmentStorage.class);

    private static final String STORAGE_SUB_DIR = "ticket";
    private static final String OCTET_STREAM = "application/octet-stream";
    private static final int HEADER_BYTES = 8192;
    private static final DateTimeFormatter MONTH_FORMATTER = DateTimeFormatter.ofPattern("yyyyMM");

    /** 扩展名 → 校验类型（ZIP 家族共用 ZIP 魔数） */
    private static final Map<String, String> EXTENSION_KINDS = Map.ofEntries(
            Map.entry(".pdf", "PDF"),
            Map.entry(".docx", "ZIP"),
            Map.entry(".xlsx", "ZIP"),
            Map.entry(".pptx", "ZIP"),
            Map.entry(".zip", "ZIP"),
            Map.entry(".png", "PNG"),
            Map.entry(".jpg", "JPEG"),
            Map.entry(".jpeg", "JPEG"),
            Map.entry(".gif", "GIF"),
            Map.entry(".txt", "TEXT"),
            Map.entry(".md", "TEXT"),
            Map.entry(".csv", "TEXT"),
            Map.entry(".log", "TEXT"));

    private static final Set<String> IMAGE_KINDS = Set.of("PNG", "JPEG", "GIF");
    private static final Set<String> TEXT_KINDS = Set.of("TEXT");

    private static final Set<String> ALLOWED_MIME_TYPES = Set.of(
            "application/pdf",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "application/zip",
            "application/x-zip-compressed",
            "image/png",
            "image/jpeg",
            "image/gif",
            "text/plain",
            "text/markdown",
            "text/csv",
            "application/octet-stream");

    private static final byte[] PDF_MAGIC = "%PDF-".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] ZIP_MAGIC = {0x50, 0x4B, 0x03, 0x04};
    private static final byte[] PNG_MAGIC = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
    private static final byte[] JPEG_MAGIC = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] GIF87_MAGIC = "GIF87a".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] GIF89_MAGIC = "GIF89a".getBytes(StandardCharsets.US_ASCII);

    private final TicketAttachmentProperties properties;

    public TicketAttachmentStorage(TicketAttachmentProperties properties) {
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
        String kind = resolveKind(originalName);
        String contentType = resolveContentType(file.getContentType(), kind);
        long maxBytes = properties.getMaxFileSize().toBytes();
        if (file.getSize() > maxBytes) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "文件大小超过上限 " + properties.getMaxFileSize().toMegabytes() + "MB");
        }

        String storedName = UUID.randomUUID() + extensionOf(originalName);
        Path dir = storageRoot().resolve(STORAGE_SUB_DIR).resolve(LocalDate.now().format(MONTH_FORMATTER));
        Path target = dir.resolve(storedName);
        try {
            Files.createDirectories(dir);
            String fileHash;
            try (InputStream in = new BufferedInputStream(file.getInputStream())) {
                byte[] header = in.readNBytes(HEADER_BYTES);
                validateMagic(kind, header);
                fileHash = writeAtomically(dir, target, header, in);
            }
            String storagePath = STORAGE_SUB_DIR + "/" + dir.getFileName() + "/" + storedName;
            return new StoredFile(originalName, storedName, storagePath, contentType,
                    file.getSize(), fileHash);
        } catch (IOException ex) {
            log.error("工单附件保存失败 fileName={}", originalName, ex);
            throw new BizException(ErrorCode.INTERNAL_ERROR, "文件保存失败，请稍后重试");
        }
    }

    /**
     * 数据库保存的是相对路径，读取时统一拼接到存储根目录，并确保不会越出存储根目录。
     */
    public Path resolvePath(String storagePath) {
        Path root = storageRoot();
        Path resolved = root.resolve(storagePath).normalize();
        if (!resolved.startsWith(root)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "附件存储路径非法");
        }
        return resolved;
    }

    private Path storageRoot() {
        return Path.of(properties.getRoot()).toAbsolutePath().normalize();
    }

    private String writeAtomically(Path dir, Path target, byte[] header, InputStream rest) throws IOException {
        MessageDigest digest = sha256();
        Path temp = Files.createTempFile(dir, "ticket-", ".part");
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
        if (name.length() > 255) {
            throw new BizException(ErrorCode.PARAM_INVALID, "文件名长度不能超过 255 个字符");
        }
        return name;
    }

    private String resolveKind(String originalName) {
        String kind = EXTENSION_KINDS.get(extensionOf(originalName).toLowerCase(Locale.ROOT));
        if (kind == null) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "仅支持 PDF/DOCX/XLSX/PPTX/ZIP/PNG/JPG/GIF/TXT/MD/CSV/LOG 文件");
        }
        return kind;
    }

    private String extensionOf(String originalName) {
        int index = originalName.lastIndexOf('.');
        return index < 0 ? "" : originalName.substring(index);
    }

    /**
     * 浏览器上报的 MIME 不可靠，只做白名单一致性校验；图片与非图片不允许互相冒充。
     */
    private String resolveContentType(String contentType, String kind) {
        String normalized = contentType == null || contentType.isBlank()
                ? OCTET_STREAM
                : contentType.trim().toLowerCase(Locale.ROOT);
        if (!ALLOWED_MIME_TYPES.contains(normalized)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "文件类型不支持：" + normalized);
        }
        boolean imageMime = normalized.startsWith("image/");
        if (imageMime && !IMAGE_KINDS.contains(kind)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "文件扩展名与类型不匹配");
        }
        if (OCTET_STREAM.equals(normalized) && IMAGE_KINDS.contains(kind)) {
            // 部分客户端对截图不上报 MIME，文件头校验已覆盖安全性
            return normalized;
        }
        if (TEXT_KINDS.contains(kind) && imageMime) {
            throw new BizException(ErrorCode.PARAM_INVALID, "文件扩展名与类型不匹配");
        }
        return normalized;
    }

    /**
     * 文件头校验：不同扩展名必须有对应的魔数，文本类前 8KB 不得含 NUL 字节。
     */
    private void validateMagic(String kind, byte[] header) {
        switch (kind) {
            case "PDF" -> requireAny(header, "文件内容不是有效的 PDF", PDF_MAGIC);
            case "ZIP" -> requireAny(header, "文件内容不是有效的 Office/ZIP 文件", ZIP_MAGIC);
            case "PNG" -> requireAny(header, "文件内容不是有效的 PNG", PNG_MAGIC);
            case "JPEG" -> requireAny(header, "文件内容不是有效的 JPEG", JPEG_MAGIC);
            case "GIF" -> {
                if (!startsWith(header, GIF87_MAGIC) && !startsWith(header, GIF89_MAGIC)) {
                    throw new BizException(ErrorCode.PARAM_INVALID, "文件内容不是有效的 GIF");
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

    private void requireAny(byte[] header, String message, byte[]... prefixes) {
        for (byte[] prefix : prefixes) {
            if (startsWith(header, prefix)) {
                return;
            }
        }
        throw new BizException(ErrorCode.PARAM_INVALID, message);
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
            long fileSize,
            String fileHash) {
    }
}
