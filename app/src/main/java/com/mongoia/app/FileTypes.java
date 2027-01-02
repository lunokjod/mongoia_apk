package com.mongoia.app;

import java.util.Locale;

/**
 * The icon and colour of a file shown in the chat (show_file): a tile like the ones in a file
 * explorer, with the icon of the file type and the name with its extension underneath.
 * Everything is decided by the extension of the file name.
 */
final class FileTypes {

    enum Kind { PDF, IMAGE, AUDIO, VIDEO, TEXT, DOC, SHEET, SLIDES, ARCHIVE, CODE, GENERIC }

    private FileTypes() {}

    static Kind kindOf(String name) {
        if (name == null) return Kind.GENERIC;
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) return Kind.GENERIC;
        String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT);
        switch (ext) {
            case "pdf":
                return Kind.PDF;
            case "png": case "jpg": case "jpeg": case "gif": case "webp": case "bmp":
            case "heic": case "heif": case "svg": case "tif": case "tiff":
                return Kind.IMAGE;
            case "mp3": case "wav": case "ogg": case "oga": case "flac": case "m4a":
            case "aac": case "opus": case "wma": case "mid": case "midi":
                return Kind.AUDIO;
            case "mp4": case "mkv": case "avi": case "mov": case "webm": case "3gp":
            case "m4v": case "wmv": case "flv":
                return Kind.VIDEO;
            case "txt": case "md": case "log": case "rtf": case "nfo":
                return Kind.TEXT;
            case "doc": case "docx": case "odt": case "pages":
                return Kind.DOC;
            case "xls": case "xlsx": case "ods": case "csv": case "numbers":
                return Kind.SHEET;
            case "ppt": case "pptx": case "odp": case "key":
                return Kind.SLIDES;
            case "zip": case "rar": case "7z": case "tar": case "gz": case "bz2":
            case "xz": case "tgz": case "iso": case "apk":
                return Kind.ARCHIVE;
            case "java": case "kt": case "py": case "js": case "ts": case "jsx": case "tsx":
            case "html": case "htm": case "css": case "xml": case "json": case "yaml":
            case "yml": case "sh": case "c": case "h": case "cpp": case "hpp": case "go":
            case "rs": case "php": case "sql": case "rb": case "pl": case "gradle":
                return Kind.CODE;
            default:
                return Kind.GENERIC;
        }
    }

    static int iconOf(Kind kind) {
        switch (kind) {
            case PDF: return R.drawable.ic_file_pdf;
            case IMAGE: return R.drawable.ic_file_image;
            case AUDIO: return R.drawable.ic_file_audio;
            case VIDEO: return R.drawable.ic_file_video;
            case TEXT: return R.drawable.ic_file_text;
            case DOC: return R.drawable.ic_file_doc;
            case SHEET: return R.drawable.ic_file_sheet;
            case SLIDES: return R.drawable.ic_file_slides;
            case ARCHIVE: return R.drawable.ic_file_archive;
            case CODE: return R.drawable.ic_file_code;
            default: return R.drawable.ic_file;
        }
    }

    static int colorOf(Kind kind) {
        switch (kind) {
            case PDF: return 0xFFEF5350;
            case IMAGE: return 0xFF66BB6A;
            case AUDIO: return 0xFFAB47BC;
            case VIDEO: return 0xFFFF7043;
            case TEXT: return 0xFF7FB3FF;
            case DOC: return 0xFF42A5F5;
            case SHEET: return 0xFF43A047;
            case SLIDES: return 0xFFFB8C00;
            case ARCHIVE: return 0xFFFFB300;
            case CODE: return 0xFF26A69A;
            default: return 0xFF90A4AE;
        }
    }
}
