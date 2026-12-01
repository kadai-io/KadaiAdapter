/*
 * Copyright [2024] [envite consulting GmbH]
 *
 *    Licensed under the Apache License, Version 2.0 (the "License");
 *    you may not use this file except in compliance with the License.
 *    You may obtain a copy of the License at
 *
 *        http://www.apache.org/licenses/LICENSE-2.0
 *
 *    Unless required by applicable law or agreed to in writing, software
 *    distributed under the License is distributed on an "AS IS" BASIS,
 *    WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *    See the License for the specific language governing permissions and
 *    limitations under the License.
 *
 *
 */

package io.kadai.adapter.integration;

import com.zaxxer.hikari.HikariDataSource;
import io.kadai.KadaiConfiguration;
import io.kadai.adapter.configuration.AdapterSpringContextProvider;
import io.kadai.adapter.systemconnector.camunda.api.impl.HttpHeaderProvider;
import io.kadai.classification.api.ClassificationService;
import io.kadai.classification.api.exceptions.ClassificationNotFoundException;
import io.kadai.classification.api.models.Classification;
import io.kadai.common.api.KadaiEngine;
import io.kadai.common.api.KadaiEngine.ConnectionManagementMode;
import io.kadai.common.test.security.JaasExtension;
import io.kadai.common.test.security.WithAccessId;
import io.kadai.impl.configuration.DbCleaner;
import io.kadai.task.api.TaskService;
import io.kadai.workbasket.api.WorkbasketPermission;
import io.kadai.workbasket.api.WorkbasketService;
import io.kadai.workbasket.api.WorkbasketType;
import io.kadai.workbasket.api.exceptions.WorkbasketNotFoundException;
import io.kadai.workbasket.api.models.Workbasket;
import io.kadai.workbasket.api.models.WorkbasketAccessItem;
import jakarta.annotation.Resource;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Parent class for integration-tests for the KADAI-Adapter. */
@ExtendWith(JaasExtension.class)
@SuppressWarnings("checkstyle:LineLength")
abstract class AbsIntegrationTest {

  protected static KadaiEngine kadaiEngine;

  static boolean isInitialised = false;

  @Value("${kadai-adapter.kernel.scheduler.start-kadai-tasks-interval}")
  protected long adapterTaskPollingInterval;

  @Value("${kadai-adapter.kernel.scheduler.complete-referenced-tasks-interval}")
  protected long adapterCompletionPollingInterval;

  @Value("${kadai-adapter.kernel.scheduler.check-finished-referenced-tasks-interval}")
  protected long adapterCancelledClaimPollingInterval;

  @Value("${kadai-adapter.kernel.scheduler.cancel-claim-referenced-tasks-interval}")
  protected long adapterClaimPollingInterval;

  @Value("${kadai-adapter.kernel.scheduler.cancel-claim-referenced-tasks-interval}")
  protected long adapterCancelPollingInterval;

  @Value("${adapter.polling.interval.adjustment.factor}")
  protected double adapterPollingIntervalAdjustmentFactor;

  @Value("${kadai-adapter.kernel.scheduler.retries-and-blocking-task-events-interval}")
  protected long adapterRetryAndBlockingInterval;

  protected String outboxBaseUrl;
  protected CamundaProcessengineRequester camundaProcessengineRequester;
  protected KadaiOutboxRequester kadaiOutboxRequester;
  protected TaskService taskService;

  @Resource(name = "camundaBpmDataSource")
  protected DataSource camundaBpmDataSource;

  protected RestClient restClient;

  @Value("${kadai-adapter.plugin.camunda7.systems[0].system-rest-url}")
  private String camundaRestUrl;

  @LocalServerPort private Integer port;

  @Autowired private HttpHeaderProvider httpHeaderProvider;

  @Autowired private ApplicationContext applicationContext;

  @Autowired private AdapterSpringContextProvider adapterSpringContextProvider;

  @Resource(name = "kadaiDataSource")
  private DataSource kadaiDataSource;

  @BeforeEach
  @WithAccessId(user = "admin")
  void setUp() throws Exception {
    // AdapterSpringContextProvider keeps the ApplicationContext in a static field. Other test
    // classes with a different configuration start (and close, via @DirtiesContext) their own
    // context, which overwrites that field. Re-point it at the context used by this test.
    adapterSpringContextProvider.setApplicationContext(applicationContext);
    // set up database connection staticly and only once.
    if (!isInitialised) {
      String schema =
          ((HikariDataSource) kadaiDataSource).getSchema() == null
              ? "KADAI"
              : ((HikariDataSource) kadaiDataSource).getSchema();
      // setup Kadai engine and clear Kadai database
      KadaiConfiguration kadaiConfiguration =
          new KadaiConfiguration.Builder(this.kadaiDataSource, false, schema)
              .initKadaiProperties()
              .build();

      kadaiEngine =
          KadaiEngine.buildKadaiEngine(kadaiConfiguration, ConnectionManagementMode.AUTOCOMMIT);

      DbCleaner cleaner = new DbCleaner();
      cleaner.clearDb(kadaiDataSource, DbCleaner.ApplicationDatabaseType.KADAI);
      cleaner.clearDb(camundaBpmDataSource, DbCleaner.ApplicationDatabaseType.CAMUNDA);

      isInitialised = true;
    }
    this.restClient =
        RestClient.builder()
            .baseUrl("http://localhost:" + port)
            .requestFactory(new HttpComponentsClientHttpRequestFactory())
            .build();
    this.outboxBaseUrl = "/outbox-rest";

    RestClient camundaRestClient =
        RestClient.builder()
            .baseUrl(getCamundaBaseUrl())
            .requestFactory(new HttpComponentsClientHttpRequestFactory())
            .build();
    this.camundaProcessengineRequester =
        new CamundaProcessengineRequester("default", camundaRestClient, this.httpHeaderProvider);
    this.kadaiOutboxRequester =
        new KadaiOutboxRequester(this.outboxBaseUrl, this.restClient, this.httpHeaderProvider);
    this.taskService = kadaiEngine.getTaskService();

    // adjust polling interval, give adapter a little more time
    this.adapterTaskPollingInterval =
        (long) (this.adapterTaskPollingInterval * adapterPollingIntervalAdjustmentFactor);
    this.adapterCompletionPollingInterval =
        (long) (this.adapterCompletionPollingInterval * adapterPollingIntervalAdjustmentFactor);
    this.adapterCancelPollingInterval =
        (long) (this.adapterCancelPollingInterval * adapterPollingIntervalAdjustmentFactor);
    initInfrastructure();
  }

  void initInfrastructure() throws Exception {
    // create workbaskets and classifications needed by the test cases.
    // since this is no testcase we cannot set a JAAS context. To be able to create workbaskets
    // and classifications anyway we use for this purpose an engine with security disabled ...
    String schema =
        ((HikariDataSource) kadaiDataSource).getSchema() == null
            ? "KADAI"
            : ((HikariDataSource) kadaiDataSource).getSchema();
    KadaiConfiguration kadaiConfiguration =
        new KadaiConfiguration.Builder(this.kadaiDataSource, false, schema)
            .initKadaiProperties()
            .build();

    KadaiEngine kadaiEngineUnsecure =
        KadaiEngine.buildKadaiEngine(kadaiConfiguration, ConnectionManagementMode.AUTOCOMMIT);

    createWorkbasket(kadaiEngineUnsecure, "GPK_KSC", "DOMAIN_A");
    createWorkbasket(kadaiEngineUnsecure, "GPK_B_KSC", "DOMAIN_B");
    createClassification(kadaiEngineUnsecure, "T6310", "DOMAIN_A");
    createClassification(kadaiEngineUnsecure, "L1050", "DOMAIN_A");
    createClassification(kadaiEngineUnsecure, "L110102", "DOMAIN_A");
    createClassification(kadaiEngineUnsecure, "T2000", "DOMAIN_A");
    createClassification(kadaiEngineUnsecure, "L1050", "DOMAIN_B");
  }

  void createWorkbasket(KadaiEngine engine, String workbasketKey, String domain) throws Exception {
    WorkbasketService workbasketService = engine.getWorkbasketService();
    try {
      workbasketService.getWorkbasket(workbasketKey, domain);
    } catch (WorkbasketNotFoundException e) {
      Workbasket wb = workbasketService.newWorkbasket(workbasketKey, domain);
      wb.setName(workbasketKey);
      wb.setOwner("teamlead_1");
      wb.setType(WorkbasketType.PERSONAL);
      wb = workbasketService.createWorkbasket(wb);
      createWorkbasketAccessList(engine, wb);
    }
  }

  private String getCamundaBaseUrl() {
    return camundaRestUrl.endsWith("/engine-rest")
        ? camundaRestUrl.substring(0, camundaRestUrl.length() - "/engine-rest".length())
        : camundaRestUrl;
  }

  private void createWorkbasketAccessList(KadaiEngine engine, Workbasket wb) throws Exception {
    WorkbasketService workbasketService = engine.getWorkbasketService();
    WorkbasketAccessItem workbasketAccessItem =
        workbasketService.newWorkbasketAccessItem(wb.getId(), wb.getOwner());
    workbasketAccessItem.setAccessName(wb.getOwner());
    workbasketAccessItem.setPermission(WorkbasketPermission.APPEND, true);
    workbasketAccessItem.setPermission(WorkbasketPermission.TRANSFER, true);
    workbasketAccessItem.setPermission(WorkbasketPermission.READ, true);
    workbasketAccessItem.setPermission(WorkbasketPermission.OPEN, true);
    workbasketAccessItem.setPermission(WorkbasketPermission.DISTRIBUTE, true);
    workbasketService.createWorkbasketAccessItem(workbasketAccessItem);
  }

  private void createClassification(KadaiEngine engine, String classificationKey, String domain)
      throws Exception {
    ClassificationService myClassificationService = engine.getClassificationService();
    try {
      myClassificationService.getClassification(classificationKey, domain);
    } catch (ClassificationNotFoundException e) {
      Classification classification =
          myClassificationService.newClassification(classificationKey, domain, "TASK");
      classification.setServiceLevel("P1D");
      myClassificationService.createClassification(classification);
    }
  }
}
