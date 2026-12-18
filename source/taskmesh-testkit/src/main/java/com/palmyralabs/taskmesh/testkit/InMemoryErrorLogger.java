/*
 * Copyright (c) 2026 Palmyra Technologies India Pvt Ltd. All rights reserved.
 *
 * This file is part of taskmesh, proprietary and confidential software of
 * Palmyra Technologies India Pvt Ltd. Unauthorized copying, modification,
 * distribution or use of this file, by any means, is strictly prohibited.
 * See LICENSE.md for the full terms. Contact: contact@palmyralabs.com
 */
package com.palmyralabs.taskmesh.testkit;

import com.palmyralabs.taskmesh.api.ErrorLogger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class InMemoryErrorLogger implements ErrorLogger {

    public record LoggedError(String itemId, String message) {
    }

    private final List<LoggedError> errors = new ArrayList<>();

    @Override
    public void log(String itemId, String message) {
        errors.add(new LoggedError(itemId, message));
    }

    public List<LoggedError> errors() {
        return Collections.unmodifiableList(errors);
    }
}
