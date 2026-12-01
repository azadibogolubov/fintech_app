package com.example.aep.web;

import com.example.aep.store.EvidenceStore;
import com.example.aep.store.SqliteEvidenceStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;

@Configuration
public class StoreConfig {
    @Bean
    public EvidenceStore evidenceStore(@Value("${aep.ledger.path:data/aep-ledger.db}") String path) {
        return new SqliteEvidenceStore(Path.of(path));
    }
}
