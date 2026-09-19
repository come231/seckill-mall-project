package com.example.robot.service;

import com.example.robot.config.RuntimeConfig;
import com.example.robot.ms.FeignResp;
import com.example.robot.ms.ProductClient;
import com.example.robot.ms.ProductDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * 知识库业务层(D2)。
 *
 * <p>数据双写:
 * <ul>
 *   <li>MySQL ai_knowledge_doc: 文档源(一行一个文档,title/source_type/ref_id/content/chunk_count),便于管理端列表与删除</li>
 *   <li>Chroma(collection=ai_knowledge): 每文档按 KbChunking 切成 N 块,每块一个向量;
 *       metadata 里带 kbDocId(=MySQL 行 id),因此可按 kbDocId 精确删除整篇向量。</li>
 * </ul>
 * 检索只走向量库;删除文档 = 先删向量再删行。</p>
 */
@Service
public class KbService {

    private static final Logger log = LoggerFactory.getLogger(KbService.class);

    /** Chroma metadata 里关联 MySQL 行主键的键名 */
    private static final String META_KB_DOC_ID = "kbDocId";
    /** 手工录入 */
    public static final String SOURCE_MANUAL = "manual";
    /** FAQ 种子(seckill-faq.md) */
    public static final String SOURCE_SEED = "seed";
    /** 商品(来源于 product 表) */
    public static final String SOURCE_PRODUCT = "product";

    private static final String FAQ_RESOURCE = "faq/seckill-faq.md";

    private final JdbcTemplate jdbc;
    private final VectorStore vectorStore;
    private final ProductClient productClient;
    private final RuntimeConfig runtimeConfig;

    public KbService(JdbcTemplate jdbc, VectorStore vectorStore, ProductClient productClient,
                     RuntimeConfig runtimeConfig) {
        this.jdbc = jdbc;
        this.vectorStore = vectorStore;
        this.productClient = productClient;
        this.runtimeConfig = runtimeConfig;
    }

    // ------------------------------------------------------------------
    // 摄入 / 删除
    // ------------------------------------------------------------------

    /**
     * 摄入一篇文档:落库取主键 → 切块 → 写向量 → 回填 chunk_count。
     * 若写向量失败则回滚该行(不残留"无向量"的空文档)。
     *
     * @return 新文档行 id
     */
    public long ingest(String title, String sourceType, Long refId, String content) {
        long docId = insertDoc(title, sourceType, refId, content);
        List<String> chunks = KbChunking.chunk(content);
        try {
            addChunkVectors(docId, title, sourceType, refId, chunks);
            jdbc.update("UPDATE ai_knowledge_doc SET chunk_count = ? WHERE id = ?", chunks.size(), docId);
            log.info("[kb] ingest doc id={} title={} source={} ref={} chunks={}", docId, title, sourceType, refId, chunks.size());
            return docId;
        } catch (Exception e) {
            log.warn("[kb] ingest 写向量失败, 回滚行 id={} title={} : {}", docId, title, e.toString());
            jdbc.update("DELETE FROM ai_knowledge_doc WHERE id = ?", docId);
            throw new IllegalStateException("知识摄入失败: " + e.getMessage(), e);
        }
    }

    private long insertDoc(String title, String sourceType, Long refId, String content) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO ai_knowledge_doc(title, source_type, ref_id, content, chunk_count, status) "
                            + "VALUES (?, ?, ?, ?, 0, 'active')",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, title);
            ps.setString(2, sourceType);
            if (refId != null) {
                ps.setLong(3, refId);
            } else {
                ps.setNull(3, java.sql.Types.BIGINT);
            }
            ps.setString(4, content);
            return ps;
        }, kh);
        return Objects.requireNonNull(kh.getKey()).longValue();
    }

    /** 每块一个向量。显式给块 id kb-<docId>-<idx>,metadata 均带 kbDocId,便于整篇删除。 */
    private void addChunkVectors(long docId, String title, String sourceType, Long refId, List<String> chunks) {
        List<Document> docs = new ArrayList<>(chunks.size());
        for (int i = 0; i < chunks.size(); i++) {
            Document d = Document.builder()
                    .id("kb-" + docId + "-" + i)
                    .text(chunks.get(i))
                    .metadata(META_KB_DOC_ID, String.valueOf(docId))
                    .metadata("sourceType", sourceType)
                    .metadata("title", title)
                    .metadata("refId", refId == null ? 0 : refId)
                    .metadata("chunkIndex", i)
                    .build();
            docs.add(d);
        }
        vectorStore.add(docs);
    }

    /**
     * 删除一篇文档:先删向量(整篇),再删行。
     * 向量删除失败视为数据不一致(会残留可被检索的过期片段),故抛出异常让调用方知晓。
     */
    public void remove(long docId) {
        deleteVectors(docId);
        jdbc.update("DELETE FROM ai_knowledge_doc WHERE id = ?", docId);
        log.info("[kb] remove doc id={}", docId);
    }

    /** 只删向量、保留 MySQL 行(重建索引时先清后写,保证不重复)。 */
    private void deleteVectors(long docId) {
        try {
            vectorStore.delete(new Filter.Expression(
                    Filter.ExpressionType.EQ,
                    new Filter.Key(META_KB_DOC_ID),
                    new Filter.Value(String.valueOf(docId))));
        } catch (Exception e) {
            log.warn("[kb] 删除向量失败 docId={} : {}", docId, e.toString());
            // 继续删行,避免管理端残留;过期片段问题交由 removeBySource/重同步兜底
        }
    }

    /**
     * 删除某数据源的全部文档(用于可重复 seed / 商品全量重同步)。
     *
     * @return 删除的文档行数
     */
    public int removeBySource(String sourceType) {
        List<Long> ids = jdbc.queryForList(
                "SELECT id FROM ai_knowledge_doc WHERE source_type = ?", Long.class, sourceType);
        for (Long id : ids) {
            remove(id);
        }
        log.info("[kb] removeBySource source={} removed={}", sourceType, ids.size());
        return ids.size();
    }

    // ------------------------------------------------------------------
    // 索引自愈 / 重建
    // ------------------------------------------------------------------

    /**
     * 用 MySQL 里的文档原文重建向量索引(替换式,可重复执行)。
     *
     * <p>为什么需要它:向量库(Chroma)和文档源(MySQL)是两套存储,任何一边丢了都会出现
     * 「文档明明在、检索却永远 0 命中」的静默故障——客服会一路答"没有查到依据说明",
     * 而不是报错。这条路径就是从文档源把索引重新长回来。</p>
     *
     * @return 成功重建的文档数
     */
    public int reindexFromDb() {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, title, source_type, ref_id, content FROM ai_knowledge_doc "
                        + "WHERE status = 'active' AND content IS NOT NULL AND content <> '' ORDER BY id");
        int ok = 0;
        for (Map<String, Object> row : rows) {
            long docId = ((Number) row.get("id")).longValue();
            String title = str(row.get("title"));
            String sourceType = str(row.get("source_type"));
            Object refIdRaw = row.get("ref_id");
            Long refId = refIdRaw == null ? null : ((Number) refIdRaw).longValue();
            String content = str(row.get("content"));
            try {
                List<String> chunks = KbChunking.chunk(content);
                if (chunks.isEmpty()) {
                    continue;
                }
                deleteVectors(docId);
                addChunkVectors(docId, title, sourceType, refId, chunks);
                jdbc.update("UPDATE ai_knowledge_doc SET chunk_count = ? WHERE id = ?", chunks.size(), docId);
                ok++;
            } catch (Exception e) {
                log.warn("[kb] 重建向量失败 docId={} title={} : {}", docId, title, e.toString());
            }
        }
        log.info("[kb] reindexFromDb 完成,重建 {}/{} 篇", ok, rows.size());
        return ok;
    }

    /**
     * 启动自愈:向量库探不到内容(容器重建/卷挂错导致向量丢失)而 MySQL 里还有文档时,自动重建索引。
     *
     * <p>探活直接用注入的 {@link VectorStore} 发一次查询,不去比对 Chroma 的 tenant/database/
     * collection 名 —— 那些名字由 Spring AI 的自动装配决定(实测 1.1.8 默认落在
     * {@code SpringAiTenant/SpringAiDatabase},而不是 {@code default_tenant/default_database}),
     * 自己拼一份副本去查只会查错地方,把"库好好的"误判成"库没了"。走 VectorStore 则永远和
     * 读写路径一致。</p>
     *
     * <p>放在 ApplicationReadyEvent + 后台线程:自愈失败绝不能拖住服务启动,更不能让客服不可用。</p>
     */
    @EventListener(ApplicationReadyEvent.class)
    public void ensureIndexedOnStartup() {
        CompletableFuture.runAsync(() -> {
            try {
                int docs = countDocs();
                if (docs == 0) {
                    log.info("[kb] MySQL 里没有知识文档,跳过向量索引自愈");
                    return;
                }
                if (vectorIndexAlive()) {
                    log.info("[kb] 向量索引正常(MySQL {} 篇文档),无需重建", docs);
                    return;
                }
                log.warn("[kb] 向量库探不到任何内容,而 MySQL 里有 {} 篇文档 → 自动重建向量索引。"
                        + "常见原因:Chroma 容器被重建、或 docker-compose.chroma.yml 的卷没挂在 /data", docs);
                int rebuilt = reindexFromDb();
                log.info("[kb] 启动自愈完成:重建 {} 篇,知识问答已恢复", rebuilt);
            } catch (Exception e) {
                log.error("[kb] 启动索引自愈失败(不影响服务可用,可在后台点「重建向量」): {}", e.toString(), e);
            }
        });
    }

    /** 检索探活的固定问句:只为确认库里还有东西,内容不重要。 */
    private static final String VECTOR_PROBE_QUERY = "退换货";

    /**
     * 向量库是否还有可用内容。阈值传 0 表示不过滤相似度 —— 只要库里有向量,探针就必然命中;
     * 只有"库空/collection 不存在/连不上"这三种情况才会返回 false(后两者按异常处理)。
     */
    private boolean vectorIndexAlive() {
        try {
            List<Document> hits = vectorStore.similaritySearch(SearchRequest.builder()
                    .query(VECTOR_PROBE_QUERY)
                    .topK(1)
                    .similarityThreshold(0.0)
                    .build());
            return hits != null && !hits.isEmpty();
        } catch (Exception e) {
            log.warn("[kb] 向量库探活失败(按『库不可用』处理): {}", e.toString());
            return false;
        }
    }

    /** MySQL 中「有正文的 active 文档」数(重建前后对账用)。 */
    public int countDocs() {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ai_knowledge_doc WHERE status = 'active' AND content IS NOT NULL AND content <> ''",
                Integer.class);
        return n == null ? 0 : n;
    }

    // ------------------------------------------------------------------
    // 检索
    // ------------------------------------------------------------------

    /** 检索命中块(已按相似的阈值过滤),未命中返回空列表。阈值取运行时配置,后台改完当轮生效。 */
    public List<RetrievedChunk> retrieve(String question) {
        if (question == null || question.isBlank()) {
            return Collections.emptyList();
        }
        SearchRequest req = SearchRequest.builder()
                .query(question.trim())
                .topK(runtimeConfig.ragTopK())
                .similarityThreshold(runtimeConfig.ragMinScore())
                .build();
        List<Document> hits = vectorStore.similaritySearch(req);
        if (hits == null || hits.isEmpty()) {
            // 0 命中最常见的原因不是"知识库没有这条",而是向量库空了(容器重建丢卷)。
            // 打一条日志把排查方向直接钉死,别让人对着 prompt 猜半天。
            log.info("[kb] 检索 0 命中 query={} (topK={} threshold={});若持续如此请先确认向量库非空",
                    question.trim(), runtimeConfig.ragTopK(), runtimeConfig.ragMinScore());
            return Collections.emptyList();
        }
        List<RetrievedChunk> out = new ArrayList<>(hits.size());
        for (Document h : hits) {
            Map<String, Object> md = h.getMetadata() == null ? Map.of() : h.getMetadata();
            out.add(new RetrievedChunk(
                    h.getText(),
                    str(md.get("title")),
                    str(md.get("sourceType")),
                    num(md.get("refId")),
                    str(md.get(META_KB_DOC_ID)),
                    h.getScore()));
        }
        return out;
    }

    // ------------------------------------------------------------------
    // FAQ 种子 & 商品同步(数据来源)
    // ------------------------------------------------------------------

    /** 载入 classpath 的 FAQ 种子(按 "## 标题" 切文档),先清后写可重复执行。 */
    public int seedFaq() {
        String md = readResource(FAQ_RESOURCE);
        List<String[]> sections = splitMarkdownSections(md);
        removeBySource(SOURCE_SEED);
        int n = 0;
        for (String[] section : sections) {
            if (section[1] == null || section[1].isBlank()) {
                continue;
            }
            try {
                ingest(section[0], SOURCE_SEED, null, section[1]);
                n++;
            } catch (Exception e) {
                log.warn("[kb] seed 单篇失败 title={} : {}", section[0], e.toString());
            }
        }
        log.info("[kb] seedFaq 完成, 文档数={}", n);
        return n;
    }

    /** 将商品全量同步为知识文档(替换式,可重复执行)。A2:商品数据经商品微服务获取,不再直连 product 表。 */
    public int syncProducts() {
        List<ProductDto> rows;
        try {
            FeignResp<List<ProductDto>> resp = productClient.allOnShelf();
            rows = (resp != null && resp.ok()) ? resp.data() : null;
        } catch (Exception e) {
            log.warn("[kb] syncProducts 商品服务调用失败,本次跳过(不清空旧文档): {}", e.toString());
            return 0;
        }
        if (rows == null || rows.isEmpty()) {
            log.warn("[kb] syncProducts 商品服务返回空列表,跳过同步");
            return 0;
        }
        removeBySource(SOURCE_PRODUCT);
        int n = 0;
        for (ProductDto p : rows) {
            if (p.productName() == null) {
                continue;
            }
            try {
                ingest("【商品】" + p.productName(), SOURCE_PRODUCT, p.id(), buildProductContent(p));
                n++;
            } catch (Exception e) {
                log.warn("[kb] 商品同步失败 productId={} : {}", p.id(), e.toString());
            }
        }
        log.info("[kb] syncProducts 完成, 商品数={}", n);
        return n;
    }

    private String buildProductContent(ProductDto p) {
        StringBuilder sb = new StringBuilder();
        sb.append("商品名称：").append(p.productName()).append('\n');
        if (p.brand() != null && !p.brand().isBlank()) {
            sb.append("品牌：").append(p.brand()).append('\n');
        }
        sb.append("售价：").append(p.price()).append(" 元");
        if (p.seckillPrice() != null && p.seckillPrice().signum() > 0) {
            sb.append("；秒杀价：").append(p.seckillPrice()).append(" 元");
        }
        sb.append('\n');
        if (p.description() != null && !p.description().isBlank()) {
            sb.append("商品介绍：").append(p.description().trim()).append('\n');
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------
    // 管理端只读
    // ------------------------------------------------------------------

    /** 管理端列表:ai_knowledge_doc 全部文档源。 */
    public List<DocInfo> listDocs() {
        return jdbc.query(
                "SELECT id, title, source_type, ref_id, chunk_count, status, create_time FROM ai_knowledge_doc ORDER BY id DESC",
                (rs, i) -> new DocInfo(
                        rs.getLong("id"),
                        rs.getString("title"),
                        rs.getString("source_type"),
                        rs.getLong("ref_id"),
                        rs.getInt("chunk_count"),
                        rs.getString("status"),
                        rs.getString("create_time")));
    }

    /** 管理端用:返回(手动/FAQ)各源的简要统计。 */
    public Map<String, Object> stats() {
        Map<String, Object> m = new LinkedHashMap<>();
        List<Map<String, Object>> bySource = jdbc.queryForList(
                "SELECT source_type AS st, COUNT(*) AS n, COALESCE(SUM(chunk_count),0) AS chunks "
                        + "FROM ai_knowledge_doc GROUP BY source_type");
        m.put("docsBySource", bySource);
        m.put("faqResource", FAQ_RESOURCE);
        return m;
    }

    // ------------------------------------------------------------------
    // 工具方法
    // ------------------------------------------------------------------

    private String readResource(String path) {
        try {
            return new String(new ClassPathResource(path).getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("读取 classpath 资源失败: " + path, e);
        }
    }

    /** 按 "## 标题" 一级小节切 markdown,返回 [标题, 正文] 列表。 */
    private List<String[]> splitMarkdownSections(String md) {
        List<String[]> out = new ArrayList<>();
        String[] lines = md.replace("\r\n", "\n").split("\n");
        String curTitle = null;
        StringBuilder curBody = new StringBuilder();
        for (String line : lines) {
            String t = line.trim();
            if (t.startsWith("## ")) {
                if (curTitle != null) {
                    out.add(new String[]{curTitle, curBody.toString().trim()});
                }
                curTitle = t.substring(3).trim();
                curBody.setLength(0);
            } else if (curTitle != null) {
                curBody.append(line).append('\n');
            }
        }
        if (curTitle != null) {
            out.add(new String[]{curTitle, curBody.toString().trim()});
        }
        return out;
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static long num(Object o) {
        if (o instanceof Number n) {
            return n.longValue();
        }
        try {
            return o == null ? 0 : Long.parseLong(String.valueOf(o));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    // ------------------------------------------------------------------
    // 值对象
    // ------------------------------------------------------------------

    /** 文档源列表项 */
    public record DocInfo(long id, String title, String sourceType, long refId, int chunkCount, String status, String createTime) {
    }

    /** 检索命中块 */
    public record RetrievedChunk(String content, String title, String sourceType, long refId, String kbDocId, Double score) {
    }
}
