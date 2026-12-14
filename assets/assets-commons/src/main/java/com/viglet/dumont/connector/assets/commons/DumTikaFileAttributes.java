/*
 *
 * Copyright (C) 2016-2024 the original author or authors.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *   (at your option) any later version.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.viglet.dumont.connector.assets.commons;

import java.io.File;

import lombok.Getter;
import lombok.Setter;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.PDF;

/**
 *
 * @author Alexandre Oliveira
 * 
 * @since 0.3.0
 *
 **/
@Setter
@Getter
public class DumTikaFileAttributes {
	private File file;
	private String content;
	private Metadata metadata;
	/** Whether extracting the text ran out of heap, so the content is empty (roadmap D389). */
	private boolean heapExhausted;

	public DumTikaFileAttributes(File file, String content, Metadata metadata) {
		super();
		this.file = file;
		this.content = content;
		this.metadata = metadata;
	}

	/** How many of the document's pages Tika OCR'd (roadmap D357); 0 when none or not a PDF. */
	public int getOcrPageCount() {
		if (metadata == null) {
			return 0;
		}
		Integer count = metadata.getInt(PDF.OCR_PAGE_COUNT);
		return count == null ? 0 : count;
	}

}
