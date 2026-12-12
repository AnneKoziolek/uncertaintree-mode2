package uncertaintree.utils;

import java.nio.file.Path;
import java.util.Collection;

import tools.vitruv.change.propagation.ChangePropagationMode;
import tools.vitruv.change.propagation.ChangePropagationSpecification;
import tools.vitruv.change.testutils.TestUserInteraction;
import tools.vitruv.framework.views.View;
import tools.vitruv.framework.views.ViewTypeFactory;
import tools.vitruv.framework.vsum.VirtualModel;
import tools.vitruv.framework.vsum.VirtualModelBuilder;
import tools.vitruv.framework.vsum.internal.InternalVirtualModel;

public class VsumUtils {
    public TestUserInteraction userInteraction = new TestUserInteraction();


    public View getDefaultView(VirtualModel vsum, Collection<Class<?>> rootTypes) {
        var selector = vsum.createSelector(ViewTypeFactory.createIdentityMappingViewType("default"));
        selector.getSelectableElements().stream()
                .filter(element -> rootTypes.stream().anyMatch(it -> it.isInstance(element)))
                .forEach(it -> selector.setSelected(it, true));
        return selector.createView();
    }

    public InternalVirtualModel createDefaultVirtualModel(Path projectPath, Iterable<ChangePropagationSpecification> additionalCPS) {
        InternalVirtualModel model;
        try { // Vitruvius 4: buildAndInitialize declares IOException (vitruv4-migration, the only source change)
            model = new VirtualModelBuilder()
                    .withStorageFolder(projectPath)
                    .withUserInteractorForResultProvider(
                            new TestUserInteraction.ResultProvider(userInteraction))
                    .withChangePropagationSpecifications(additionalCPS)
                    .buildAndInitialize();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        model.setChangePropagationMode(ChangePropagationMode.TRANSITIVE_CYCLIC);
        return model;
    }
    
}
