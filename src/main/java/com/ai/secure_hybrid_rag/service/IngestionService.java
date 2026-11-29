package com.ai.secure_hybrid_rag.service;

import java.util.ArrayList;
import java.util.List;

import org.springframework.ai.document.Document;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.ai.secure_hybrid_rag.guardrails.PiiRedactor;
import com.ai.secure_hybrid_rag.ingestion.ChunkEntity;
import com.ai.secure_hybrid_rag.ingestion.ChunkRepository;
import com.ai.secure_hybrid_rag.ingestion.DocumentEntity;
import com.ai.secure_hybrid_rag.ingestion.DocumentRepository;
import com.ai.secure_hybrid_rag.ingestion.IngestionResult;

import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class IngestionService {

	private final DocumentRepository documentRepository;
	private final ChunkRepository chunkRepository;
	private final TokenTextSplitter splitter = TokenTextSplitter.builder().withChunkSize(500).build();
	private final PiiRedactor piiRedactor;

	public IngestionService(DocumentRepository documentRepository, ChunkRepository chunkRepository, PiiRedactor piiRedactor) {
		this.documentRepository = documentRepository;
		this.chunkRepository = chunkRepository;
		this.piiRedactor = piiRedactor;
	}

	@Transactional
	public IngestionResult ingest(Resource pdf, String title, String department, short clearanceLevel) {
		long start = System.nanoTime();
		String fileName = pdf.getFilename();

		var reader = new PagePdfDocumentReader(pdf);
		List<Document> pages = reader.get();
		List<Document> docs = pages.stream()
				.filter(d -> d.getText() != null && !d.getText().isBlank())
				.map(d -> new Document(piiRedactor.redact(d.getText().replaceAll("\\s+", " ")).trim(), d.getMetadata()))
				.toList();

		List<Document> chunks = splitter.split(docs);

		if (chunks.isEmpty()) {
			// Never log document text here or below: ids, names and counts only.
			log.warn("Rejected document file={} pages={} reason=no_extractable_text", fileName, pages.size());
			throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT,
					"No extractable text in " + fileName);
		}

		DocumentEntity docEntity = documentRepository.save(new DocumentEntity(title, fileName));

		List<ChunkEntity> chunkEntities = new ArrayList<>();
		for (int i = 0; i < chunks.size(); i++) {
			chunkEntities.add(new ChunkEntity(docEntity.getId(), i, chunks.get(i).getText(), department, clearanceLevel));
		}
		chunkRepository.saveAll(chunkEntities);

		long durationMs = (System.nanoTime() - start) / 1_000_000;
		log.info("Ingested document id={} file={} department={} clearanceLevel={} pages={} chunks={} durationMs={}",
				docEntity.getId(), fileName, department, clearanceLevel, pages.size(), chunkEntities.size(), durationMs);

		return new IngestionResult(docEntity.getId(), chunkEntities.size());
	}
}
