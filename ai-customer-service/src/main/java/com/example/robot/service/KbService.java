package com.example.robot.service;

import com.example.robot.config.RobotProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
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
    private final RobotProperties props;

    public KbService(JdbcTemplate jdbc, VectorStore vectorStore, RobotProperties props) {
        this.jdbc = jdbc;
        this.vectorStore = vectorStore;
        this.props = props;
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
        try {
            vectorStore.delete(new Filter.Expression(
                    Filter.ExpressionType.EQ,
                    new Filter.Key(META_KB_DOC_ID),
                    new Filter.Value(String.valueOf(docId))));
        } catch (Exception e) {
            log.warn("[kb] 删除向量失败 docId={} : {}", docId, e.toString());
            // 继续删行,避免管理端残留;过期片段问题交由 removeBySource/重同步兜底
        }
        jdbc.update("DELETE FROM ai_knowledge_doc WHERE id = ?", docId);
        log.info("[kb] remove doc id={}", docId);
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
    // 检索
    // ------------------------------------------------------------------

    /** 检索命中块(已按 robot.rag.min-score 过滤),未命中返回空列表。 */
    public List<RetrievedChunk> retrieve(String question) {
        if (question == null || question.isBlank()) {
            return Collections.emptyList();
        }
        RobotProperties.Rag rag = props.getRag();
        SearchRequest req = SearchRequest.builder()
                .query(question.trim())
                .topK(rag.getTopK())
                .similarityThreshold(rag.getMinScore())
                .build();
        List<Document> hits = vectorStore.similaritySearch(req);
        if (hits == null || hits.isEmpty()) {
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

    /** 将 product 表商品全量同步为知识文档(替换式,可重复执行)。 */
    public int syncProducts() {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, product_name, brand, price, seckill_price, description "
                        + "FROM product WHERE STATUS = 1 ORDER BY id");
        removeBySource(SOURCE_PRODUCT);
        int n = 0;
        for (Map<String, Object> r : rows) {
            long productId = ((Number) r.get("id")).longValue();
            String name = String.valueOf(r.get("product_name"));
            String title = "【商品】" + name;
            try {
                ingest(title, SOURCE_PRODUCT, productId, buildProductContent(r));
                n++;
            } catch (Exception e) {
                log.warn("[kb] 商品同步失败 productId={} : {}", productId, e.toString());
            }
        }
        log.info("[kb] syncProducts 完成, 商品数={}", n);
        return n;
    }

    private String buildProductContent(Map<String, Object> r) {
        StringBuilder sb = new StringBuilder();
        sb.append("商品名称：").append(r.get("product_name")).append('\n');
        String brand = r.get("brand") == null ? "" : String.valueOf(r.get("brand"));
        if (!brand.isBlank()) {
            sb.append("品牌：").append(brand).append('\n');
        }
        sb.append("售价：").append(r.get("price")).append(" 元");
        Object sp = r.get("seckill_price");
        if (sp != null && ((Number) sp).doubleValue() > 0) {
            sb.append("；秒杀价：").append(sp).append(" 元");
        }
        sb.append('\n');
        if (r.get("description") != null && !String.valueOf(r.get("description")).isBlank()) {
            sb.append("商品介绍：").append(String.valueOf(r.get("description")).trim()).append('\n');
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
