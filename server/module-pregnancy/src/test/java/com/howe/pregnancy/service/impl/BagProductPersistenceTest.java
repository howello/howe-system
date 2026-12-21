package com.howe.pregnancy.service.impl;

import cn.hutool.core.io.FileUtil;
import com.alibaba.fastjson2.JSON;
import com.howe.pregnancy.domain.PregBagItem;
import com.howe.pregnancy.domain.dto.BagProduct;
import com.howe.pregnancy.mapper.PregBagMapper;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.io.File;
import java.math.BigDecimal;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.*;

/** 使用隔离内存库验证新增与编辑的实际映射。 */
class BagProductPersistenceTest {

    /** 老物品仍可读取，保留原图与报价后编辑基础字段不会丢失快照。 */
    @Test
    void roundTrip() throws Exception {
        SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
        factory.setDataSource(new DriverManagerDataSource("jdbc:h2:mem:;MODE=MySQL"));
        factory.setMapperLocations(new ClassPathResource("mapper/pregnancy/PregBagMapper.xml"));
        try (var session = factory.getObject().openSession();
             Statement stmt = session.getConnection().createStatement()) {
            String sql = FileUtil.readUtf8String(new File(System.getProperty("basedir", "."), "../sql/pregnancy.sql"));
            int start = sql.indexOf("create table preg_bag_item (");
            // H2 的 JSON 类型会把 JDBC 字符串再编码一层，此处用文本模拟 MySQL 的 JSON 读写。
            stmt.execute(sql.substring(start, sql.indexOf(") engine=", start) + 1).replace(" json ", " varchar(4096) "));
            PregBagMapper mapper = session.getMapper(PregBagMapper.class);
            var item = new PregBagItem();
            item.setBagId(1L);
            item.setCategory("BABY");
            item.setPrepared(false);
            item.setName("奶瓶");
            item.setSortOrder(1);
            mapper.insertItem(item);
            var old = mapper.selectItemById(item.getId());
            assertNull(JSON.parseObject(old.getProductJson(), BagProduct.class));
            var product = new BagProduct("jd", "玻璃奶瓶", "160ml", "123", "123", "yuantoutao", "123",
                    "示例店铺", "yuantoutao", "2026-12-21T00:00:00Z");
            item.setProductJson(JSON.toJSONString(product));
            item.setImageFileId(9007199254740993L);
            item.setReferencePrice(new BigDecimal("19.90"));
            mapper.insertItem(item);
            var saved = mapper.selectItemById(item.getId());
            assertEquals(product, JSON.parseObject(saved.getProductJson(), BagProduct.class));
            assertEquals(item.getImageFileId(), saved.getImageFileId());
            assertEquals(item.getReferencePrice(), saved.getReferencePrice());
            saved.setName("备用奶瓶");
            assertEquals(1, mapper.updateItem(saved));
            assertEquals(0, mapper.updateItem(saved));
            var updated = mapper.selectItemById(saved.getId());
            assertEquals("备用奶瓶", updated.getName());
            assertEquals(item.getProductJson(), updated.getProductJson());
            assertEquals(item.getImageFileId(), updated.getImageFileId());
            assertNull(updated.getChannel());
        }
    }
}
