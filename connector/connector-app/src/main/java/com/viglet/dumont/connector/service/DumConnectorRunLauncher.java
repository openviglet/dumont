/*
 * Copyright (C) 2016-2026 the original author or authors.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without
 * even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with this program. If
 * not, see <https://www.gnu.org/licenses/>.
 */

package com.viglet.dumont.connector.service;

import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * Runs a started run off the request thread (D379), on the executor every other {@code @Async}
 * entry point uses. A bean of its own because {@code @Async} does not apply to a call a bean makes
 * on itself. Implements no interface on purpose: the async proxy then subclasses it, so it is
 * injected by its class. Constructed directly, as tests do, it runs the task in the caller's thread.
 */
@Component
public class DumConnectorRunLauncher {

    @Async
    public void launch(Runnable run) {
        run.run();
    }
}
