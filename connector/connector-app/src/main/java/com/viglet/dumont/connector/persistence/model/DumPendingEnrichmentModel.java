/*
 *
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
package com.viglet.dumont.connector.persistence.model;

import java.io.Serial;
import java.io.Serializable;
import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * One record's wait on an asynchronous enricher (roadmap <strong>D358</strong>): the correlation id
 * its service answers under, since when, the answer once it arrived, and when the wait was closed.
 * A closed row is kept a while so an answer arriving after it is told it came too late, not that
 * the id is unknown.
 *
 * @author Alexandre Oliveira
 * @since 2026.3.1
 */
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Getter
@Setter
@Entity
@Table(name = "dum_pending_enrichment", indexes = {
        @Index(name = "ix_dum_pending_enrichment_key", columnList = "source, record_id, enricher"),
        @Index(name = "ix_dum_pending_enrichment_correlation", columnList = "correlation_id"),
        @Index(name = "ix_dum_pending_enrichment_closed", columnList = "closed_at") })
public class DumPendingEnrichmentModel implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private long id;

    @Column(name = "source", nullable = false)
    private String source;

    @Column(name = "record_id", nullable = false)
    private String recordId;

    @Column(name = "enricher", nullable = false)
    private String enricher;

    @Column(name = "correlation_id", nullable = false)
    private String correlationId;

    @Column(name = "since", nullable = false)
    private Instant since;

    /** The contributions as JSON, once the service answered; {@code null} while it works. */
    @Lob
    @Column(name = "answer_json")
    private String answerJson;

    /** When the wait was closed; {@code null} while it is open. */
    @Column(name = "closed_at")
    private Instant closedAt;
}
