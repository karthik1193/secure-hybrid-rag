package com.ai.secure_hybrid_rag.service;

import java.util.ArrayList;
import java.util.List;

import com.ai.secure_hybrid_rag.guardrails.PiiRedactor;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ai.secure_hybrid_rag.ingestion.ChunkEntity;
import com.ai.secure_hybrid_rag.ingestion.ChunkRepository;
import com.ai.secure_hybrid_rag.ingestion.DocumentEntity;
import com.ai.secure_hybrid_rag.ingestion.DocumentRepository;
import com.ai.secure_hybrid_rag.ingestion.IngestionResult;
import org.springframework.web.server.ResponseStatusException;

@Service
public class IngestionService {

	private final DocumentRepository documentRepository; 
	private final ChunkRepository chunkRepository;
	private final TokenTextSplitter splitter =  TokenTextSplitter.builder().withChunkSize(500).build();
	private final PiiRedactor piiRedactor;

	public IngestionService(DocumentRepository documentRepository, ChunkRepository chunkRepository, PiiRedactor piiRedactor) {
		this.documentRepository = documentRepository;
		this.chunkRepository = chunkRepository;
		this.piiRedactor = piiRedactor;
	}
	
	@Transactional
	public IngestionResult ingest(Resource pdf, String title, String department, short clearanceLevel) {
		
		var reader = new PagePdfDocumentReader(pdf);
		List<Document> pages = reader.get();
		List<Document> docs = pages.stream()
				.filter(d -> d.getText() != null && !d.getText().isBlank())
				.map(d -> new Document(piiRedactor.redact(d.getText().replaceAll("\\s+", " ")).trim(), d.getMetadata()))
				.toList();
		
		List<Document> chunks =  splitter.split(docs);

		if (chunks.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT,
					"No extractable text in " + pdf.getFilename());
		}

		DocumentEntity docEntity = documentRepository.save(new DocumentEntity(title, pdf.getFilename()));
		
		List<ChunkEntity> chunkEntity = new ArrayList<>();
		for (int i = 0; i <chunks.size(); i++) {
			chunkEntity.add(new ChunkEntity(docEntity.getId(), i, chunks.get(i).getText(), department, clearanceLevel));
		}
		
		 chunkRepository.saveAll(chunkEntity);
		return new IngestionResult(docEntity.getId(), chunkEntity.size());
	}
	
}
