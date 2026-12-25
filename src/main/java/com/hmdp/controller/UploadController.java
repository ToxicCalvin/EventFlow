package com.hmdp.controller;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.StrUtil;
import com.hmdp.dto.Result;
import com.hmdp.utils.SystemConstants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("upload")
public class UploadController {

    @PostMapping("blog")
    public Result uploadImage(@RequestParam("file") MultipartFile image) {
        try {
            String originalFilename = image.getOriginalFilename();
            String fileName = createNewFileName(originalFilename);
            image.transferTo(new File(SystemConstants.IMAGE_UPLOAD_DIR, fileName));
            log.debug("文件上传成功，{}", fileName);
            return Result.ok(fileName);
        } catch (IOException e) {
            throw new RuntimeException("文件上传失败", e);
        }
    }

    @GetMapping("/blog/delete")
    public Result deleteBlogImg(@RequestParam("name") String filename) {
        final File file;
        try {
            file = resolveBlogImage(new File(SystemConstants.IMAGE_UPLOAD_DIR), filename);
        } catch (IOException | IllegalArgumentException e) {
            return Result.fail("错误的文件名称");
        }
        if (file.isDirectory()) return Result.fail("错误的文件名称");
        FileUtil.del(file);
        return Result.ok();
    }

    static File resolveBlogImage(File root, String filename) throws IOException {
        if (filename == null || !filename.matches(
                "/?blogs/(?:[0-9]|1[0-5])/(?:[0-9]|1[0-5])/[0-9a-fA-F-]{36}\\.[a-zA-Z0-9]{1,10}")) {
            throw new IllegalArgumentException("Invalid image name");
        }
        File canonicalRoot = root.getCanonicalFile();
        String relative = filename.startsWith("/") ? filename.substring(1) : filename;
        File target = new File(canonicalRoot, relative).getCanonicalFile();
        if (!target.toPath().startsWith(canonicalRoot.toPath())) {
            throw new IllegalArgumentException("Image path escapes upload directory");
        }
        return target;
    }

    private String createNewFileName(String originalFilename) {
        String suffix = StrUtil.subAfter(originalFilename, ".", true);
        String name = UUID.randomUUID().toString();
        int hash = name.hashCode();
        int d1 = hash & 0xF;
        int d2 = (hash >> 4) & 0xF;
        File dir = new File(SystemConstants.IMAGE_UPLOAD_DIR, StrUtil.format("/blogs/{}/{}", d1, d2));
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return StrUtil.format("/blogs/{}/{}/{}.{}", d1, d2, name, suffix);
    }

}
