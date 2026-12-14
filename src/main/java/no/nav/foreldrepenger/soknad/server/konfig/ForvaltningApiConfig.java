package no.nav.foreldrepenger.soknad.server.konfig;

import java.util.HashSet;
import java.util.Set;

import io.swagger.v3.rest.integration.resources.OpenApiResource;
import jakarta.ws.rs.ApplicationPath;
import jakarta.ws.rs.core.Application;
import no.nav.foreldrepenger.konfig.Environment;
import no.nav.foreldrepenger.soknad.server.forvaltning.ForvaltningMellomlagringRest;
import no.nav.foreldrepenger.soknad.server.forvaltning.ForvaltningSoknadRest;
import no.nav.vedtak.felles.prosesstask.rest.ProsessTaskRestTjeneste;
import no.nav.vedtak.openapi.OpenApiUtils;
import no.nav.vedtak.server.rest.AuthenticationFilter;
import no.nav.vedtak.server.rest.ForvaltningAuthorizationFilter;
import no.nav.vedtak.server.rest.FpRestJacksonFeature;

@ApplicationPath(ForvaltningApiConfig.API_URI)
public class ForvaltningApiConfig extends Application {
    public static final String API_URI = "/forvaltning/api";

    private static final Environment ENV = Environment.current();

    public ForvaltningApiConfig() {
        registerOpenApi();
    }

    @Override
    public Set<Class<?>> getClasses() {
        var classes = new HashSet<Class<?>>(getForvaltningKlasser());
        classes.add(AuthenticationFilter.class);
        classes.add(FpRestJacksonFeature.class);
        classes.add(ForvaltningAuthorizationFilter.class); // Autorisering – drift
        classes.add(OpenApiResource.class);
        return Set.copyOf(classes);
    }

    private static Set<Class<?>> getForvaltningKlasser() {
        return Set.of(
            ProsessTaskRestTjeneste.class,
            ForvaltningMellomlagringRest.class,
            ForvaltningSoknadRest.class
        );
    }

    private void registerOpenApi() {
        var contextPath = ENV.getProperty("context.path", "/fpsoknad");
        OpenApiUtils.setupOpenApi("Fpsoknad Forvaltning - søknad og ettersendelser",
            contextPath, getForvaltningKlasser(), this);
    }
}
