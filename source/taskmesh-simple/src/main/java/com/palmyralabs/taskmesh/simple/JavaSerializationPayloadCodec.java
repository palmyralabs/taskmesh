package com.palmyralabs.taskmesh.simple;

import com.palmyralabs.taskmesh.api.PayloadCodec;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.UncheckedIOException;

public class JavaSerializationPayloadCodec implements PayloadCodec {

    @Override
    public Object decode(byte[] raw) {
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(raw))) {
            return in.readObject();
        } catch (IOException | ClassNotFoundException e) {
            throw new UncheckedIOException("Failed to decode payload",
                    e instanceof IOException io ? io : new IOException(e));
        }
    }

    @Override
    public byte[] encode(Object payload) {
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(payload);
            out.flush();
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to encode payload", e);
        }
    }
}
