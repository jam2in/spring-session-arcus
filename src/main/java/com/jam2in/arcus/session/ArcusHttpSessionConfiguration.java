package com.jam2in.arcus.session;

import net.spy.memcached.ArcusClient;
import net.spy.memcached.ArcusClientPool;
import net.spy.memcached.ConnectionFactoryBuilder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.EmbeddedValueResolverAware;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.ImportAware;
import org.springframework.core.annotation.AnnotationAttributes;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.session.FlushMode;
import org.springframework.session.MapSession;
import org.springframework.session.SaveMode;
import org.springframework.session.SessionRepository;
import org.springframework.session.config.SessionRepositoryCustomizer;
import org.springframework.session.config.annotation.web.http.SpringHttpSessionConfiguration;
import org.springframework.util.Assert;
import org.springframework.util.StringUtils;
import org.springframework.util.StringValueResolver;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Configuration
@Import(SpringHttpSessionConfiguration.class)
public class ArcusHttpSessionConfiguration<T extends SessionRepository> implements EmbeddedValueResolverAware, ImportAware {
    private Duration maxInactiveInterval = Duration.ofSeconds(MapSession.DEFAULT_MAX_INACTIVE_INTERVAL_SECONDS);
    private String namespace = ArcusSessionRepository.DEFAULT_KEY_NAMESPACE;
    private FlushMode flushMode = FlushMode.ON_SAVE;
    private SaveMode saveMode = SaveMode.ON_SET_ATTRIBUTE;
    private List<SessionRepositoryCustomizer<T>> sessionRepositoryCustomizers;
    public void setMaxInactiveInterval(Duration maxInactiveInterval) {
        this.maxInactiveInterval = maxInactiveInterval;
    }

    @Deprecated
    public void setMaxInactiveIntervalInSeconds(int maxInactiveIntervalInSeconds) {
        setMaxInactiveInterval(Duration.ofSeconds(maxInactiveIntervalInSeconds));
    }

    protected Duration getMaxInactiveInterval() {
        return this.maxInactiveInterval;
    }

    public void setNamespace(String namespace) {
        Assert.hasText(namespace, "namespace must not be empty");
        this.namespace = namespace;
    }

    protected String getNamespace() {
        return this.namespace;
    }

    public void setFlushMode(FlushMode flushMode) {
        Assert.notNull(flushMode, "flushMode must not be null");
        this.flushMode = flushMode;
    }

    protected FlushMode getFlushMode() {
        return this.flushMode;
    }

    public void setSaveMode(SaveMode saveMode) {
        Assert.notNull(saveMode, "saveMode must not be null");
        this.saveMode = saveMode;
    }

    protected SaveMode getSaveMode() {
        return this.saveMode;
    }

    @Autowired(required = false)
    public void setSessionRepositoryCustomizer(
            ObjectProvider<SessionRepositoryCustomizer<T>> sessionRepositoryCustomizers) {
        this.sessionRepositoryCustomizers = sessionRepositoryCustomizers.orderedStream().collect(Collectors.toList());
    }

    protected List<SessionRepositoryCustomizer<T>> getSessionRepositoryCustomizers() {
        return this.sessionRepositoryCustomizers;
    }

    @Bean
    protected ArcusClientPool arcusClientPool(@Value("${arcus.host-ports}") String hostPorts, @Value("${arcus.service-code}") String serviceCode) {
        ArcusClientPool arcusClientPool = ArcusClient.createArcusClientPool(hostPorts, serviceCode, new ConnectionFactoryBuilder(), 10);
        arcusClientPool.flush("spring");
        return arcusClientPool;
    }

    private StringValueResolver embeddedValueResolver;

    @Bean
    public ArcusSessionRepository sessionRepository(ArcusClientPool pool) {
        ArcusSessionRepository repository = new ArcusSessionRepository(pool);
        repository.setFlushMode(flushMode);
        repository.setSaveMode(saveMode);
        return repository;
    }

    @Override
    public void setEmbeddedValueResolver(StringValueResolver resolver) {
        this.embeddedValueResolver = resolver;
    }

    @Override
    public void setImportMetadata(AnnotationMetadata importMetadata) {
        Map<String, Object> attributeMap = importMetadata
                .getAnnotationAttributes(EnableArcusHttpSession.class.getName());
        AnnotationAttributes attributes = AnnotationAttributes.fromMap(attributeMap);
        if (attributes == null) {
            return;
        }
        setMaxInactiveInterval(Duration.ofSeconds(attributes.<Integer>getNumber("maxInactiveIntervalInSeconds")));
        String redisNamespaceValue = attributes.getString("namespace");
        if (StringUtils.hasText(redisNamespaceValue)) {
            setNamespace(this.embeddedValueResolver.resolveStringValue(redisNamespaceValue));
        }
        setFlushMode(attributes.getEnum("flushMode"));
        setSaveMode(attributes.getEnum("saveMode"));
    }
}
