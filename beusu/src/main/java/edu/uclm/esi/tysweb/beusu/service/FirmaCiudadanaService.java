package edu.uclm.esi.tysweb.beusu.service;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Optional;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import edu.uclm.esi.tysweb.beusu.dao.FirmaCiudadanaDao;
import edu.uclm.esi.tysweb.beusu.model.FirmaCiudadana;

@Service
public class FirmaCiudadanaService {
    private final FirmaCiudadanaDao firmas;

    public FirmaCiudadanaService(FirmaCiudadanaDao firmas) {
        this.firmas = firmas;
    }

    public byte[] validar(String base64) {
        if (base64 == null || base64.length() > 131072) throw invalid();
        try {
            byte[] bytes = Base64.getDecoder().decode(base64);
            if (bytes.length > FirmaCiudadana.MAX_PNG_BYTES) throw invalid();
            try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
                var reader = ImageIO.getImageReadersByFormatName("png").next();
                try {
                    reader.setInput(stream, true, true);
                    int width = reader.getWidth(0);
                    int height = reader.getHeight(0);
                    if (width < 120 || width > 800 || height < 60 || height > 320) throw invalid();
                    return normalizar(reader.read(0));
                } finally {
                    reader.dispose();
                }
            }
        } catch (IllegalArgumentException | IOException exception) {
            throw invalid();
        }
    }

    public void guardar(String usuarioId, byte[] png) {
        this.firmas.save(new FirmaCiudadana(usuarioId, png));
    }

    public void borrar(String usuarioId) {
        this.firmas.deleteById(usuarioId);
    }

    public Optional<byte[]> consultar(String usuarioId) {
        return this.firmas.findById(usuarioId).map(FirmaCiudadana::getPng);
    }

    private static byte[] normalizar(BufferedImage image) throws IOException {
        var normalized = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
        var graphics = normalized.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, normalized.getWidth(), normalized.getHeight());
            graphics.drawImage(image, 0, 0, null);
        } finally {
            graphics.dispose();
        }
        int ink = 0;
        for (int rgb : normalized.getRGB(0, 0, normalized.getWidth(), normalized.getHeight(), null, 0, normalized.getWidth())) {
            if ((rgb & 0xffffff) < 0xdddddd) ink++;
        }
        if (ink < 24) throw invalid();
        var result = new ByteArrayOutputStream();
        try (var stream = new MemoryCacheImageOutputStream(result)) {
            ImageIO.write(normalized, "png", stream);
        }
        if (result.size() > FirmaCiudadana.MAX_PNG_BYTES) throw invalid();
        return result.toByteArray();
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dibuja una firma válida en el recuadro.");
    }
}
