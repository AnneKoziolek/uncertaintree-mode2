package uncertaintree.vsum.execution;

import java.nio.file.Path;
import java.util.List;

import tools.vitruv.change.propagation.ChangePropagationSpecification;

public record VitruvTestViewDefinition(
        Path nominalVsumDirectory,
        Iterable<ChangePropagationSpecification> changePropagationSpecifications,
        List<Class<?>> rootTypes
) {}