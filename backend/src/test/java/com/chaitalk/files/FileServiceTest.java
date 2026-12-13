package com.chaitalk.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.chaitalk.chat.ChatRepos.MemberRepository;
import com.chaitalk.common.AppException;
import com.chaitalk.common.ErrorCode;
import com.chaitalk.user.UserRepository;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class FileServiceTest {
    StoredFileRepository files = mock(StoredFileRepository.class);
    FileStorage storage = mock(FileStorage.class);
    MemberRepository members = mock(MemberRepository.class);
    FileService svc;
    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0};

    @BeforeEach
    void setUp() {
        svc = new FileService(files, storage, members, mock(UserRepository.class));
        when(files.save(any(StoredFile.class))).thenAnswer(i -> {
            StoredFile f = i.getArgument(0);
            f.id = "f1";
            return f;
        });
    }

    private static void rejects(Runnable r, ErrorCode code) {
        assertThatThrownBy(r::run).isInstanceOfSatisfying(AppException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    @Test
    void acceptsRealPng() throws Exception {
        var dto = svc.upload("u1", new MockMultipartFile("file", "../../etc/pic.png", "image/png", PNG));
        assertThat(dto.name()).isEqualTo("pic.png"); // path stripped
        verify(storage).put(any(), any(), eq("image/png"));
    }

    @Test
    void rejectsImageThatIsNotAnImage() {
        rejects(() -> svc.upload("u1", new MockMultipartFile("file", "x.png", "image/png", "<script>alert(1)</script>".getBytes())),
                ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void rejectsSvgAndHtml() {
        rejects(() -> svc.upload("u1", new MockMultipartFile("file", "x.svg", "image/svg+xml", "<svg/>".getBytes())), ErrorCode.VALIDATION_FAILED);
        rejects(() -> svc.upload("u1", new MockMultipartFile("file", "x.html", "text/html", "<h1/>".getBytes())), ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void rejectsOversizeAndEmpty() {
        rejects(() -> svc.upload("u1", new MockMultipartFile("file", "big.pdf", "application/pdf", new byte[11 * 1024 * 1024])), ErrorCode.PAYLOAD_TOO_LARGE);
        rejects(() -> svc.upload("u1", new MockMultipartFile("file", "e.pdf", "application/pdf", new byte[0])), ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void strangerCannotOpenAttachmentButConversationMemberCan() {
        StoredFile f = new StoredFile();
        f.id = "f1"; f.ownerId = "owner"; f.conversationId = "c1"; f.storageKey = "k";
        when(files.findById("f1")).thenReturn(Optional.of(f));
        when(members.existsByConversationIdAndUserId("c1", "member")).thenReturn(true);
        rejects(() -> svc.open("stranger", "f1"), ErrorCode.NOT_FOUND);
        assertThat(svc.open("member", "f1")).isNotNull();
    }

    @Test
    void unattachedFileIsPrivateToUploader() {
        StoredFile f = new StoredFile();
        f.id = "f2"; f.ownerId = "owner"; f.storageKey = "k";
        when(files.findById("f2")).thenReturn(Optional.of(f));
        rejects(() -> svc.open("someone", "f2"), ErrorCode.NOT_FOUND);
    }

    @Test
    void cannotAttachSomeoneElsesFile() {
        StoredFile f = new StoredFile();
        f.id = "f3"; f.ownerId = "owner";
        when(files.findById("f3")).thenReturn(Optional.of(f));
        rejects(() -> svc.claim("thief", "c1", java.util.List.of("f3")), ErrorCode.BAD_REQUEST);
    }
}
