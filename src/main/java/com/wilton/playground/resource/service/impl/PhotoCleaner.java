package com.wilton.playground.resource.service.impl;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.resource.domain.FileFormat;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.foreign.Arena;
import java.nio.channels.FileChannel;
import java.nio.channels.FileChannel.MapMode;
import java.nio.file.Files;
import java.nio.file.Path;

final class PhotoCleaner {

    private PhotoCleaner() {}

    static void clean(FileFormat format, Path sent, Path clean) throws IOException {
        try (Arena arena = Arena.ofConfined();
                FileChannel file = FileChannel.open(sent);
                OutputStream out = new BufferedOutputStream(Files.newOutputStream(clean))) {
            PhotoReader in = new PhotoReader(file.map(MapMode.READ_ONLY, 0, file.size(), arena));
            switch (format) {
                case JPEG -> JpegCleaner.clean(in, out);
                case PNG -> PngCleaner.clean(in, out);
                case WEBP -> WebpCleaner.clean(in, out);
                case GIF -> GifCleaner.clean(in, out);
                case MP4, QUICKTIME, WEBM -> throw new InputNotAcceptedException();
            }
        }
    }
}
