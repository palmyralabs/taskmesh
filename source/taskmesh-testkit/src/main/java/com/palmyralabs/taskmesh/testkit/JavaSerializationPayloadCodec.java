/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.testkit;

import com.palmyralabs.taskmesh.api.PayloadCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.UncheckedIOException;

public class JavaSerializationPayloadCodec implements PayloadCodec {

    private static final Logger LOG = LoggerFactory.getLogger(JavaSerializationPayloadCodec.class);

    @Override
    public Object decode(byte[] raw) {
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(raw))) {
            return in.readObject();
        } catch (IOException | ClassNotFoundException e) {
            LOG.error("Failed to decode payload", e);
            throw new UncheckedIOException("Failed to decode payload", wrapIfNeeded(e));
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

    private static IOException wrapIfNeeded(Exception e) {
        return e instanceof IOException io ? io : new IOException(e);
    }
}
