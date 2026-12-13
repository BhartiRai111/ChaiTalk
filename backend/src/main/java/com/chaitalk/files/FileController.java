package com.chaitalk.files;

import com.chaitalk.auth.AuthUser;
import com.chaitalk.files.FileService.FileDto;
import com.chaitalk.user.UserDto;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api")
public class FileController {
    private final FileService files;

    public FileController(FileService files) {
        this.files = files;
    }

    @PostMapping("/files")
    @ResponseStatus(HttpStatus.CREATED)
    public FileDto upload(@AuthenticationPrincipal AuthUser me, @RequestParam("file") MultipartFile file) {
        return files.upload(me.userId(), file);
    }

    @PostMapping("/users/me/avatar")
    public UserDto avatar(@AuthenticationPrincipal AuthUser me, @RequestParam("file") MultipartFile file) {
        return files.setAvatar(me.userId(), file);
    }

    /** Images render inline; every other type is forced to download as an opaque binary, so uploads can never run as a page. */
    @GetMapping("/files/{id}")
    public ResponseEntity<InputStreamResource> download(@AuthenticationPrincipal AuthUser me, @PathVariable String id) throws IOException {
        var d = files.open(me.userId(), id);
        var type = d.inline() ? MediaType.parseMediaType(d.file().contentType) : MediaType.APPLICATION_OCTET_STREAM;
        var disposition = (d.inline() ? ContentDisposition.inline() : ContentDisposition.attachment())
                .filename(d.file().name, java.nio.charset.StandardCharsets.UTF_8).build();
        return ResponseEntity.ok()
                .contentType(type)
                .contentLength(d.file().size)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS).cachePrivate())
                .body(new InputStreamResource(d.data()));
    }
}
