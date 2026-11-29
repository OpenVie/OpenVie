# Python AI modular-monolith guide

## The four non-negotiable rules

1. **Cross modules only through `<module>.api` or `<module>.api.event`:** Never import another module's `internal`, `transport`, concrete service, or SDK client directly.
2. **Synchronous boundaries use capability protocols:** Expose small `typing.Protocol` interfaces, frozen dataclasses, and boundary exceptions. Never leak Qdrant/Kuzu models or web request objects.
3. **One module exclusively owns each persistent resource:** No direct access to another module's Qdrant collection, Kuzu database, or Redis key family.
4. **Independent reactions use durable events:** Document ingestion uses RabbitMQ and Redis checkpoints for crash-resilient asynchronous processing.

## Allowed dependency graph

```text
generation -> retrieval.api, model.api, common
retrieval  -> index.api, graph.api, model.api, common
ingestion  -> index.api, graph.api, model.api, common.storage
index      -> common
graph      -> common
model      -> common
lakehouse  -> common
bootstrap  -> wires all modules together
maintenance-> module APIs and common
```

## Module catalog and resource ownership

| Module | Responsibility | Synchronous API boundary | Exclusive resources |
| --- | --- | --- | --- |
| `generation` | Answer generation, query planning, spreadsheet calculations, answer cache | `GenerationApi`, `GenerationCacheMaintenanceApi` | Qdrant `semantic_answer_cache_v1`, Redis namespace `generation` |
| `retrieval` | Fusion, reranking, contextual query expansion, neighbor and table completion | `RetrievalApi` | Redis namespace `retrieval` |
| `ingestion` | Text parsing, chunking, graph extraction, worker checkpoints, status events | `IngestionApi`, `DocumentIndexLifecycleApi`, `IngestionCheckpointMaintenanceApi` | RabbitMQ queues, Redis `ccn:v1:ingestion:*` |
| `index` | Dense/sparse vector indexing, document unit listing, table row queries | `KnowledgeIndexCommandApi`, `KnowledgeIndexQueryApi` | Qdrant `knowledge_units_v2` |
| `graph` | Kuzu schema, graph entity projection, relationship traversal | `GraphProjectionApi`, `GraphQueryApi` | Kuzu database, graph-service HTTP |
| `model` | Ollama chat adapter, BGE-M3 and BM25 embeddings, token limit handling | `ChatModelApi`, `TextEmbeddingApi`, `SparseEmbeddingApi` | Redis namespace `model` |
| `lakehouse` | DuckDB/Parquet analytics, CDC ingest, quality/lineage | HTTP transport + `Lakehouse*` models | Parquet in SeaweedFS/S3, DuckDB |

## Durable document ingestion

Job checkpoints live in Redis (AOF enabled for durability, keys under `ccn:v1:ingestion:*`); each phase transition is an atomic Lua script:
```text
CLAIMED -> PROCESSING_PUBLISHED -> INDEX_REPLACED -> GRAPH_REPLACED
        -> COMPLETED_PUBLISHED -> COMPLETE
```
After a failure, the recovery command republishes incomplete jobs, up to 100 per run:
```bash
make -C rag-chatbot-fastapi recover-ingestion-checkpoints
```

## Code placement reference

| Code type | Target location |
| --- | --- |
| Cross-module protocol | `<module>.api` |
| Boundary command / result / enum | `<module>.api` |
| Module-internal application logic | `<module>.internal` |
| Transport mapping (gRPC, HTTP, RabbitMQ) | `<module>.transport` |
| Dependency injection and composition | `bootstrap` |
| Business-neutral technical utilities | `common` |
| Maintenance commands | `maintenance` |

## Architecture enforcement

Run the complete Python verification suite:
```bash
make -C rag-chatbot-fastapi check PYTHON=python3.11
```
`tests/test_architecture.py` inspects AST import trees and rejects any cross-module import violation or resource access leak with zero allowlist exceptions.
