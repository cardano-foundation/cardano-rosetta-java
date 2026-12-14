package org.cardanofoundation.rosetta.yaciindexer;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.ComponentScans;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;
import com.bloxbean.cardano.yaci.core.config.YaciConfig;

import org.cardanofoundation.rosetta.yaciindexer.config.ConfigurationH2;

@SpringBootApplication
@EnableScheduling
@Import(ConfigurationH2.class)
@EntityScan({
    "org.cardanofoundation.rosetta.yaciindexer.stores.txsize.model"
})
@EnableJpaRepositories({
    "org.cardanofoundation.rosetta.yaciindexer.stores.txsize.model"
})
@ComponentScans({
    @ComponentScan("org.cardanofoundation.rosetta.yaciindexer.service"),
    @ComponentScan("org.cardanofoundation.rosetta.yaciindexer.job"),
    @ComponentScan("org.cardanofoundation.rosetta.yaciindexer.stores.txsize"),
    @ComponentScan("org.cardanofoundation.rosetta.yaciindexer.stores.balance"),
    @ComponentScan("org.cardanofoundation.rosetta.yaciindexer.stores.addresstx"),
    @ComponentScan("org.cardanofoundation.rosetta.yaciindexer.resource"),
    @ComponentScan("org.cardanofoundation.rosetta.yaciindexer.health"),
    @ComponentScan("org.cardanofoundation.rosetta.yaciindexer.indexes")
})
public class YaciIndexerApplication {

  public static void main(String[] args) {
    YaciConfig.INSTANCE.setReturnBlockCbor(true);
    YaciConfig.INSTANCE.setReturnTxBodyCbor(true);
    YaciConfig.INSTANCE.setReturnFullTxCbor(true);
    SpringApplication.run(YaciIndexerApplication.class, args);
  }

}
