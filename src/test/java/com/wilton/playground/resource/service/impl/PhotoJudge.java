package com.wilton.playground.resource.service.impl;

import com.drew.imaging.ImageMetadataReader;
import com.drew.imaging.ImageProcessingException;
import com.drew.metadata.Directory;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.ExifThumbnailDirectory;
import com.drew.metadata.exif.GpsDirectory;
import com.drew.metadata.icc.IccDirectory;
import com.drew.metadata.xmp.XmpDirectory;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

public record PhotoJudge(
        boolean hasPosition, boolean hasPreview, boolean hasColourProfile, Integer turning, String words) {

    public static PhotoJudge read(byte[] photo) {
        Metadata found;
        try {
            found = ImageMetadataReader.readMetadata(new ByteArrayInputStream(photo));
        } catch (ImageProcessingException | IOException e) {
            throw new IllegalArgumentException("The photo cannot be read", e);
        }
        ExifIFD0Directory exif = found.getFirstDirectoryOfType(ExifIFD0Directory.class);
        String words = StreamSupport.stream(found.getDirectories().spliterator(), false)
                .flatMap(PhotoJudge::wordsOf)
                .collect(Collectors.joining("\n"));
        boolean hasPosition = words.contains("GPSLatitude")
                || found.getDirectoriesOfType(GpsDirectory.class).stream()
                        .anyMatch(position -> position.getGeoLocation() != null);
        return new PhotoJudge(
                hasPosition,
                found.containsDirectoryOfType(ExifThumbnailDirectory.class),
                found.containsDirectoryOfType(IccDirectory.class),
                exif == null ? null : exif.getInteger(ExifIFD0Directory.TAG_ORIENTATION),
                words);
    }

    private static Stream<String> wordsOf(Directory directory) {
        Stream<String> tags = directory.getTags().stream().map(tag -> tag.getTagName() + ": " + tag.getDescription());
        if (directory instanceof XmpDirectory xmp) {
            Map<String, String> properties = xmp.getXmpProperties();
            return Stream.concat(
                    tags, properties.entrySet().stream().map(entry -> entry.getKey() + ": " + entry.getValue()));
        }
        return tags;
    }
}
