package com.xiptvplay.app;

import java.io.File;
import java.io.IOException;

final class DownloadTarget {
    // Only a file created by this invocation may be truncated or removed on failure.
    static File reserve(File directory, String name) throws IOException {
        if (name.isEmpty() || !name.equals(new File(name).getName()) || name.equals(".") || name.equals(".."))
            throw new IOException("Geçersiz dosya adı.");
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0,dot) : name;
        String extension = dot > 0 ? name.substring(dot) : "";
        for (int i=0;i<10000;i++) {
            File target = new File(directory,stem+(i==0?"":" ("+i+")")+extension);
            if (target.createNewFile()) return target;
        }
        throw new IOException("Boş dosya adı bulunamadı.");
    }
}
