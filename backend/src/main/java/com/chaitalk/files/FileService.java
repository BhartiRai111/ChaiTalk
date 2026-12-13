package com.chaitalk.files;

import com.chaitalk.chat.ChatRepos.MemberRepository;
import com.chaitalk.chat.Message.Attachment;
import com.chaitalk.common.AppException;
import com.chaitalk.common.ErrorCode;
import com.chaitalk.user.User;
import com.chaitalk.user.UserDto;
import com.chaitalk.user.UserRepository;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class FileService {
    public static final long MAX_BYTES = 10L * 1024 * 1024;
    public static final long MAX_AVATAR_BYTES = 2L * 1024 * 1024;
    static final Set<String> IMAGE_TYPES = Set.of("image/png", "image/jpeg", "image/gif", "image/webp");
    // SVG and HTML are deliberately absent: they can carry scripts.
    static final Set<String> OTHER_TYPES = Set.of("application/pdf", "text/plain", "application/zip",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation");

    public record FileDto(String id, String name, String contentType, long size) {}

    public record Download(StoredFile file, InputStream data) {
        public boolean inline() {
            return IMAGE_TYPES.contains(file.contentType);
        }
    }

    private final StoredFileRepository files;
    private final FileStorage storage;
    private final MemberRepository members;
    private final UserRepository users;

    public FileService(StoredFileRepository files, FileStorage storage, MemberRepository members, UserRepository users) {
        this.files = files;
        this.storage = storage;
        this.members = members;
        this.users = users;
    }

    public FileDto upload(String me, MultipartFile upload) {
        return toDto(store(me, upload, false, MAX_BYTES));
    }

    public UserDto setAvatar(String me, MultipartFile upload) {
        StoredFile f = store(me, upload, true, MAX_AVATAR_BYTES);
        if (!IMAGE_TYPES.contains(f.contentType)) {
            storage.delete(f.storageKey);
            files.delete(f);
            throw new AppException(ErrorCode.VALIDATION_FAILED, "Profile picture must be a PNG, JPEG, GIF or WebP image");
        }
        User u = users.findById(me).orElseThrow(() -> new AppException(ErrorCode.UNAUTHORIZED, "User not found"));
        String old = u.avatarFileId;
        u.avatarFileId = f.id;
        users.save(u);
        if (old != null) files.findById(old).ifPresent(this::remove);
        return UserDto.of(u);
    }

    /** Access: the uploader, any signed-in user for avatars, or a member of the conversation the file was sent to. */
    public Download open(String me, String fileId) {
        StoredFile f = files.findById(fileId).orElseThrow(this::notFound);
        boolean allowed = f.ownerId.equals(me) || f.avatar
                || (f.conversationId != null && members.existsByConversationIdAndUserId(f.conversationId, me));
        if (!allowed) throw notFound();
        try {
            return new Download(f, storage.get(f.storageKey));
        } catch (IOException e) {
            throw notFound();
        }
    }

    /** Attaches uploaded files to a conversation when a message is sent. Safe to repeat for the same message. */
    public List<Attachment> claim(String me, String conversationId, List<String> ids) {
        List<Attachment> out = new ArrayList<>();
        if (ids == null) return out;
        for (String id : ids) {
            StoredFile f = files.findById(id).filter(x -> x.ownerId.equals(me) && !x.avatar
                    && (x.conversationId == null || x.conversationId.equals(conversationId)))
                    .orElseThrow(() -> new AppException(ErrorCode.BAD_REQUEST, "Unknown or already used attachment"));
            if (f.conversationId == null) {
                f.conversationId = conversationId;
                files.save(f);
            }
            Attachment a = new Attachment();
            a.id = f.id;
            a.name = f.name;
            a.contentType = f.contentType;
            a.size = f.size;
            out.add(a);
        }
        return out;
    }

    public void deleteAll(List<Attachment> attachments) {
        for (Attachment a : attachments) files.findById(a.id).ifPresent(this::remove);
    }

    // ---------- internals ----------

    private StoredFile store(String me, MultipartFile upload, boolean avatar, long maxBytes) {
        if (upload == null || upload.isEmpty()) throw new AppException(ErrorCode.VALIDATION_FAILED, "Empty file");
        if (upload.getSize() > maxBytes) {
            throw new AppException(ErrorCode.PAYLOAD_TOO_LARGE, "File too large (max " + maxBytes / 1024 / 1024 + " MB)");
        }
        byte[] data;
        try {
            data = upload.getBytes();
        } catch (IOException e) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Could not read the upload");
        }
        String type = upload.getContentType() == null ? "" : upload.getContentType().toLowerCase();
        if (IMAGE_TYPES.contains(type)) {
            // Do not trust the declared type: an "image" must actually start like one.
            if (!looksLike(type, data)) throw new AppException(ErrorCode.VALIDATION_FAILED, "File is not a valid " + type);
        } else if (!OTHER_TYPES.contains(type)) {
            throw new AppException(ErrorCode.VALIDATION_FAILED, "File type not allowed");
        }
        StoredFile f = new StoredFile();
        f.ownerId = me;
        f.name = cleanName(upload.getOriginalFilename());
        f.contentType = type;
        f.size = data.length;
        f.avatar = avatar;
        f.storageKey = UUID.randomUUID().toString(); // server-generated: no user input ever reaches the storage path
        try {
            storage.put(f.storageKey, data, type);
        } catch (IOException e) {
            throw new AppException(ErrorCode.INTERNAL_ERROR, "Could not store the file");
        }
        return files.save(f);
    }

    static boolean looksLike(String type, byte[] d) {
        return switch (type) {
            case "image/png" -> d.length > 8 && (d[0] & 0xFF) == 0x89 && d[1] == 'P' && d[2] == 'N' && d[3] == 'G';
            case "image/jpeg" -> d.length > 3 && (d[0] & 0xFF) == 0xFF && (d[1] & 0xFF) == 0xD8 && (d[2] & 0xFF) == 0xFF;
            case "image/gif" -> d.length > 6 && d[0] == 'G' && d[1] == 'I' && d[2] == 'F' && d[3] == '8';
            case "image/webp" -> d.length > 12 && d[0] == 'R' && d[1] == 'I' && d[2] == 'F' && d[3] == 'F'
                    && d[8] == 'W' && d[9] == 'E' && d[10] == 'B' && d[11] == 'P';
            default -> false;
        };
    }

    static String cleanName(String original) {
        String n = original == null ? "file" : original.replace('\\', '/');
        n = n.substring(n.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}\"<>|:*?]", "_").trim();
        if (n.isEmpty()) n = "file";
        return n.length() > 120 ? n.substring(n.length() - 120) : n;
    }

    private void remove(StoredFile f) {
        storage.delete(f.storageKey);
        files.delete(f);
    }

    private static FileDto toDto(StoredFile f) {
        return new FileDto(f.id, f.name, f.contentType, f.size);
    }

    private AppException notFound() {
        return new AppException(ErrorCode.NOT_FOUND, "File not found");
    }
}
