package com.liskovsoft.smartyoutubetv2.tv.ui.ondemand;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.widget.ImageView;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

final class SignInQr {
    private static final int SIZE = 252;

    private SignInQr() {}

    static boolean show(ImageView view, String code) {
        if (code == null || code.trim().isEmpty()) return false;
        String url = "https://youtube.com/qr/activate/" + Uri.encode(code.trim().replaceAll("\\s+", "-"));
        try {
            BitMatrix modules = new QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, SIZE, SIZE);
            int[] pixels = new int[SIZE * SIZE];
            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE; x++) {
                    pixels[y * SIZE + x] = modules.get(x, y) ? Color.BLACK : Color.WHITE;
                }
            }
            view.setImageBitmap(Bitmap.createBitmap(pixels, SIZE, SIZE, Bitmap.Config.ARGB_8888));
            return true;
        } catch (WriterException | IllegalArgumentException invalidCode) {
            return false;
        }
    }
}
