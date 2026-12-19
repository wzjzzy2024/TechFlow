package com.techflow.module.ai;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface KbMapper {
    class Entry {
        public Long id;
        public long ownerId;
        public String scope;
        public String fileName;
        public String fileType;
        public long fileSize;
        public String storagePath;
        public int chunkCount;
        public String parseStatus;
        public String errorMsg;
        public LocalDateTime createdAt;
    }

    @Insert("""
        INSERT INTO kb_document(owner_id,scope,file_name,file_type,file_size,storage_path)
        VALUES(#{ownerId},#{scope},#{fileName},#{fileType},#{fileSize},#{storagePath})
        """)
    @Options(useGeneratedKeys=true,keyProperty="id")
    int insert(Entry entry);

    @Select("SELECT * FROM kb_document WHERE id=#{id}")
    Entry get(long id);

    String FILTER = """
        WHERE (scope='PUBLIC' OR owner_id=#{owner})
        AND (#{scope}='ALL' OR scope=#{scope})
        """;

    @Select("SELECT COUNT(*) FROM kb_document " + FILTER)
    long count(long owner, String scope);

    @Select("SELECT * FROM kb_document " + FILTER + " ORDER BY id DESC LIMIT #{size} OFFSET #{offset}")
    List<Entry> list(long owner, String scope, long offset, int size);

    @Update("UPDATE kb_document SET parse_status='INDEXING' WHERE id=#{id} AND parse_status='PENDING'")
    int start(long id);

    @Update("UPDATE kb_document SET parse_status=#{status},chunk_count=#{count},error_msg=#{error} WHERE id=#{id}")
    int finish(long id, String status, int count, String error);

    @Update("UPDATE kb_document SET parse_status='DELETING' WHERE id=#{id} AND parse_status IN ('READY','FAILED')")
    int deleting(long id);

    @Delete("DELETE FROM kb_document WHERE id=#{id} AND parse_status='DELETING'")
    int remove(long id);
}
