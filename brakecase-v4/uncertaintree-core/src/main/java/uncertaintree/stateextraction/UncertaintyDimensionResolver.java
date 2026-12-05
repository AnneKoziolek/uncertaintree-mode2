package uncertaintree.stateextraction;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.emf.common.util.EList;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EDataType;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.util.EcoreUtil;

import uncertainty.BooleanChoiceDomain;
import uncertainty.Effect;
import uncertainty.ExistenceDomain;
import uncertainty.FixedContinuousRange;
import uncertainty.FixedDiscreteRange;
import uncertainty.ParameterizedContinuousRange;
import uncertainty.ParameterizedDiscreteRange;
import uncertainty.ReferenceChoiceDomain;
import uncertainty.Range;
import uncertainty.StringChoiceDomain;
import uncertainty.StructuralEffectTypeRepresentation;
import uncertainty.Uncertainty;
import uncertainty.UncertaintyDomain;
import uncertainty.UncertaintyPackage;
import uncertainty.UncertaintyLocation;

/**
 * Resolves one uncertainty for one concrete EObject into a finite attribute dimension.
 *
 * <p>The resolver is intentionally independent from VSUM-level exploration. This lets
 * single-object exploration and multi-object/grouped VSUM exploration reuse the same
 * value derivation rules.</p>
 */
public class UncertaintyDimensionResolver {

    private static final double CONTINUOUS_COMPARISON_EPSILON = 1.0e-6d;
    private static final double CONTINUOUS_REALIZATION_KEY_SCALE = 1_000_000.0d;
    private static final String EXISTENCE_ACTION_ATTRIBUTE = "__uncertaintree_exists__";

    public static String existenceActionAttributeName() {
        return EXISTENCE_ACTION_ATTRIBUTE;
    }

    public static boolean isExistenceActionAttributeName(String attributeName) {
        return EXISTENCE_ACTION_ATTRIBUTE.equals(attributeName);
    }

    public boolean isRelevantForEObject(Uncertainty uncertainty, EObject targetEObject) {
        if (uncertainty == null || targetEObject == null) {
            return false;
        }

        UncertaintyLocation location = uncertainty.getUncertaintyLocation();
        if (location == null) {
            return false;
        }

        EList<EObject> referenced = location.getReferencedComponents();
        if (referenced == null || referenced.isEmpty()) {
            return false;
        }

        for (EObject referencedObject : referenced) {
            if (EObjectLogicalIdentity.same(referencedObject, targetEObject)) {
                return true;
            }
        }

        return false;
    }

    public ResolvedUncertaintyDimension resolve(Uncertainty uncertainty, EObject targetEObject) {
        if (!isRelevantForEObject(uncertainty, targetEObject)) {
            return null;
        }

        UncertaintyLocation location = uncertainty.getUncertaintyLocation();
        if (location == null) {
            return null;
        }

        Effect effect = uncertainty.getEffect();
        if (effect == null) {
            return null;
        }

        Range range = effect.getRange();
        UncertaintyDomain uncertaintyDomain = range != null ? range : effect.getUncertaintydomain();
        if (uncertaintyDomain == null) {
            return null;
        }

        StructuralEffectTypeRepresentation representation = effect.getRepresentation();
        if (representation == null) {
            return null;
        }

        if (uncertaintyDomain instanceof ExistenceDomain existenceDomain) {
            if (representation != StructuralEffectTypeRepresentation.DISCRETE) {
                return null;
            }
            return resolveExistenceDimension(targetEObject, existenceDomain);
        }

        String parameterLocation = location.getParameterLocation();
        if (parameterLocation == null || parameterLocation.isBlank()) {
            return null;
        }

        EStructuralFeature feature = targetEObject.eClass().getEStructuralFeature(parameterLocation);
        if (feature == null) {
            return null;
        }

        if (uncertaintyDomain instanceof ReferenceChoiceDomain referenceChoiceDomain) {
            if (!matchesRepresentation(effect, uncertaintyDomain, StructuralEffectTypeRepresentation.DISCRETE)) {
                return null;
            }
            if (!(feature instanceof EReference reference) || reference.isMany()) {
                return null;
            }
            return resolveReferenceChoiceDimension(feature, referenceChoiceDomain);
        }

        if (!(feature instanceof EAttribute attribute)) {
            return null;
        }

        EDataType attributeType = attribute.getEAttributeType();
        boolean isIntegral = isWholeNumberType(attributeType);
        boolean isFloating = isFloatingType(attributeType);
        boolean isBoolean = isBooleanType(attributeType);
        boolean isString = isStringType(attributeType);
        boolean isNumeric = isIntegral || isFloating;
        StringEncodedNumericAttribute stringEncodedNumeric = parseStringEncodedNumericAttribute(targetEObject.eGet(attribute));

        if (uncertaintyDomain instanceof FixedDiscreteRange || uncertaintyDomain instanceof ParameterizedDiscreteRange) {
            if (!matchesRepresentation(effect, uncertaintyDomain, StructuralEffectTypeRepresentation.DISCRETE)) {
                return null;
            }
            if (isNumeric) {
                return resolveDiscreteDimension(attribute, targetEObject, (Range) uncertaintyDomain);
            }
            if (isString && stringEncodedNumeric != null) {
                return resolveStringEncodedDiscreteDimension(attribute, targetEObject, (Range) uncertaintyDomain, stringEncodedNumeric);
            }
            return null;
        }

        if (uncertaintyDomain instanceof FixedContinuousRange || uncertaintyDomain instanceof ParameterizedContinuousRange) {
            if (!matchesRepresentation(effect, uncertaintyDomain, StructuralEffectTypeRepresentation.CONTINOUS)) {
                return null;
            }
            if (isFloating) {
                return resolveContinuousDimension(attribute, targetEObject, (Range) uncertaintyDomain);
            }
            if (isString && stringEncodedNumeric != null) {
                return resolveStringEncodedContinuousDimension(attribute, targetEObject, (Range) uncertaintyDomain, stringEncodedNumeric);
            }
            return null;
        }

        if (uncertaintyDomain instanceof BooleanChoiceDomain booleanChoiceDomain) {
            if (!matchesRepresentation(effect, uncertaintyDomain, StructuralEffectTypeRepresentation.DISCRETE)) {
                return null;
            }
            if (!isBoolean) {
                return null;
            }
            return resolveBooleanChoiceDimension(attribute, targetEObject, booleanChoiceDomain);
        }

        if (uncertaintyDomain instanceof StringChoiceDomain stringChoiceDomain) {
            if (!matchesRepresentation(effect, uncertaintyDomain, StructuralEffectTypeRepresentation.DISCRETE)) {
                return null;
            }
            if (!isString) {
                return null;
            }
            return resolveStringChoiceDimension(attribute, targetEObject, stringChoiceDomain);
        }

        return null;
    }

    private ResolvedUncertaintyDimension resolveDiscreteDimension(
            EAttribute attribute,
            EObject targetEObject,
            Range range) {

        Object currentValue = targetEObject.eGet(attribute);
        if (!(currentValue instanceof Number currentNumber)) {
            return null;
        }

        List<PossibleValue> possibleValues = new ArrayList<>();

        if (range instanceof FixedDiscreteRange fixedRange) {
            long min = fixedRange.getMin();
            long max = fixedRange.getMax();

            if (min > max) {
                throw new IllegalArgumentException("FixedDiscreteRange min > max for attribute " + attribute.getName());
            }

            for (long v = min; v <= max; v++) {
                Object castValue = castAbsoluteDiscreteValueToAttributeType(v, attribute.getEAttributeType());
                possibleValues.add(new PossibleValue(castValue, 0.0f, Long.valueOf(v)));
            }
        } else if (range instanceof ParameterizedDiscreteRange parameterizedRange) {
            long minOffset = -parameterizedRange.getMin();
            long maxOffset = parameterizedRange.getMax();

            if (minOffset > maxOffset) {
                throw new IllegalArgumentException(
                        "ParameterizedDiscreteRange resolves to min > max for attribute " + attribute.getName());
            }

            for (long offset = minOffset; offset <= maxOffset; offset++) {
                Object castValue = castShiftedDiscreteValueToAttributeType(
                        currentNumber,
                        offset,
                        attribute.getEAttributeType());
                possibleValues.add(new PossibleValue(castValue, 0.0f, Long.valueOf(offset)));
            }
        }

        if (possibleValues.isEmpty()) {
            return null;
        }

        return buildResolvedDimension(attribute, possibleValues);
    }

    private ResolvedUncertaintyDimension resolveReferenceChoiceDimension(
            EStructuralFeature feature,
            ReferenceChoiceDomain domain) {

        List<PossibleValue> possibleValues = new ArrayList<>(domain.getChoices().size());
        for (EObject choice : domain.getChoices()) {
            if (choice == null) {
                continue;
            }
            String choiceHandle = EcoreUtil.getURI(choice).toString();
            if (containsStringChoice(possibleValues, choiceHandle)) {
                continue;
            }
            possibleValues.add(new PossibleValue(choiceHandle, 0.0f, choiceHandle));
        }

        if (possibleValues.isEmpty()) {
            throw new IllegalArgumentException(
                    "ReferenceChoiceDomain must define at least one choice for feature " + feature.getName());
        }

        Class<?> javaType = feature.getEType().getInstanceClass();
        if (javaType == null) {
            javaType = EObject.class;
        }

        return new ResolvedUncertaintyDimension(
                feature.getName(),
                javaType,
                normalizePossibleValues(possibleValues)
        );
    }

    private ResolvedUncertaintyDimension resolveStringEncodedDiscreteDimension(
            EAttribute attribute,
            EObject targetEObject,
            Range range,
            StringEncodedNumericAttribute currentAttribute) {

        List<PossibleValue> possibleValues = new ArrayList<>();
        String originalLexeme = currentAttribute.originalLexeme();
        double currentValue = currentAttribute.numericValue();

        if (range instanceof FixedDiscreteRange fixedRange) {
            long min = fixedRange.getMin();
            long max = fixedRange.getMax();

            if (min > max) {
                throw new IllegalArgumentException("FixedDiscreteRange min > max for attribute " + attribute.getName());
            }

            for (long value = min; value <= max; value++) {
                possibleValues.add(new PossibleValue(
                        formatStringEncodedNumericValue(value, originalLexeme),
                        0.0f,
                        Long.valueOf(value)));
            }
        } else if (range instanceof ParameterizedDiscreteRange parameterizedRange) {
            long minOffset = -parameterizedRange.getMin();
            long maxOffset = parameterizedRange.getMax();

            if (minOffset > maxOffset) {
                throw new IllegalArgumentException(
                        "ParameterizedDiscreteRange resolves to min > max for attribute " + attribute.getName());
            }

            for (long offset = minOffset; offset <= maxOffset; offset++) {
                possibleValues.add(new PossibleValue(
                        formatStringEncodedNumericValue(currentValue + offset, originalLexeme),
                        0.0f,
                        Long.valueOf(offset)));
            }
        }

        if (possibleValues.isEmpty()) {
            return null;
        }

        return buildResolvedDimension(attribute, possibleValues);
    }

    private ResolvedUncertaintyDimension resolveExistenceDimension(
            EObject targetEObject,
            ExistenceDomain domain) {

        List<PossibleValue> possibleValues = new ArrayList<>(2);

        if (domain.isAllowExists()) {
            possibleValues.add(new PossibleValue(Boolean.TRUE, 0.0f, Boolean.TRUE));
        }
        if (domain.isAllowAbsent()) {
            possibleValues.add(new PossibleValue(Boolean.FALSE, 0.0f, Boolean.FALSE));
        }

        if (possibleValues.isEmpty()) {
            throw new IllegalArgumentException(
                    "ExistenceDomain must allow at least one realization for EObject "
                            + targetEObject.eClass().getName());
        }

        return new ResolvedUncertaintyDimension(
                EXISTENCE_ACTION_ATTRIBUTE,
                Boolean.class,
                normalizePossibleValues(possibleValues));
    }

    private ResolvedUncertaintyDimension resolveContinuousDimension(
            EAttribute attribute,
            EObject targetEObject,
            Range range) {

        Object currentValue = targetEObject.eGet(attribute);
        if (!(currentValue instanceof Number currentNumber)) {
            return null;
        }

        ContinuousBounds bounds = resolveContinuousBounds(range, currentNumber.doubleValue(), attribute.getName());
        double tolerance = continuousTolerance(bounds.min(), bounds.max(), currentNumber.doubleValue(), bounds.stepSize());

        List<PossibleValue> possibleValues = new ArrayList<>();
        double current = currentNumber.doubleValue();

        if (isWithinBounds(current, bounds.min(), bounds.max(), tolerance)) {
            addContinuousSample(
                    possibleValues,
                    current,
                    continuousRealizationKey(0.0d),
                    attribute.getEAttributeType(),
                    tolerance);
        }

        collectContinuousSweep(
                possibleValues,
                current,
                bounds.min(),
                bounds.max(),
                bounds.stepSize(),
                +1,
                attribute.getEAttributeType(),
                tolerance);
        addContinuousSample(
                possibleValues,
                bounds.max(),
                continuousRealizationKey(bounds.max() - current),
                attribute.getEAttributeType(),
                tolerance);

        collectContinuousSweep(
                possibleValues,
                current,
                bounds.min(),
                bounds.max(),
                bounds.stepSize(),
                -1,
                attribute.getEAttributeType(),
                tolerance);
        addContinuousSample(
                possibleValues,
                bounds.min(),
                continuousRealizationKey(bounds.min() - current),
                attribute.getEAttributeType(),
                tolerance);

        if (possibleValues.isEmpty()) {
            return null;
        }

        return buildResolvedDimension(attribute, possibleValues);
    }

    private ResolvedUncertaintyDimension resolveStringEncodedContinuousDimension(
            EAttribute attribute,
            EObject targetEObject,
            Range range,
            StringEncodedNumericAttribute currentAttribute) {

        double current = currentAttribute.numericValue();
        String originalLexeme = currentAttribute.originalLexeme();
        ContinuousBounds bounds = resolveContinuousBounds(range, current, attribute.getName());
        double tolerance = continuousTolerance(bounds.min(), bounds.max(), current, bounds.stepSize());

        List<PossibleValue> possibleValues = new ArrayList<>();

        if (isWithinBounds(current, bounds.min(), bounds.max(), tolerance)) {
            addStringEncodedContinuousSample(
                    possibleValues,
                    current,
                    continuousRealizationKey(0.0d),
                    originalLexeme,
                    tolerance);
        }

        collectStringEncodedContinuousSweep(
                possibleValues,
                current,
                bounds.min(),
                bounds.max(),
                bounds.stepSize(),
                +1,
                originalLexeme,
                tolerance);
        addStringEncodedContinuousSample(
                possibleValues,
                bounds.max(),
                continuousRealizationKey(bounds.max() - current),
                originalLexeme,
                tolerance);

        collectStringEncodedContinuousSweep(
                possibleValues,
                current,
                bounds.min(),
                bounds.max(),
                bounds.stepSize(),
                -1,
                originalLexeme,
                tolerance);
        addStringEncodedContinuousSample(
                possibleValues,
                bounds.min(),
                continuousRealizationKey(bounds.min() - current),
                originalLexeme,
                tolerance);

        if (possibleValues.isEmpty()) {
            return null;
        }

        return buildResolvedDimension(attribute, possibleValues);
    }

    private ResolvedUncertaintyDimension resolveBooleanChoiceDimension(
            EAttribute attribute,
            EObject targetEObject,
            BooleanChoiceDomain domain) {

        Object currentValue = targetEObject.eGet(attribute);
        if (!(currentValue instanceof Boolean)) {
            return null;
        }

        List<PossibleValue> possibleValues = new ArrayList<>(2);

        if (domain.isAllowFalse()) {
            possibleValues.add(new PossibleValue(Boolean.FALSE, 0.0f, Boolean.FALSE));
        }
        if (domain.isAllowTrue()) {
            possibleValues.add(new PossibleValue(Boolean.TRUE, 0.0f, Boolean.TRUE));
        }

        if (possibleValues.isEmpty()) {
            throw new IllegalArgumentException(
                    "BooleanChoiceDomain must allow at least one value for attribute " + attribute.getName());
        }

        return buildResolvedDimension(attribute, possibleValues);
    }

    private ResolvedUncertaintyDimension resolveStringChoiceDimension(
            EAttribute attribute,
            EObject targetEObject,
            StringChoiceDomain domain) {

        Object currentValue = targetEObject.eGet(attribute);
        if (currentValue != null && !(currentValue instanceof String)) {
            return null;
        }

        List<PossibleValue> possibleValues = new ArrayList<>(domain.getChoices().size());
        for (String choice : domain.getChoices()) {
            if (choice == null) {
                continue;
            }
            if (containsStringChoice(possibleValues, choice)) {
                continue;
            }
            possibleValues.add(new PossibleValue(choice, 0.0f, choice));
        }

        if (possibleValues.isEmpty()) {
            throw new IllegalArgumentException(
                    "StringChoiceDomain must define at least one choice for attribute " + attribute.getName());
        }

        return buildResolvedDimension(attribute, possibleValues);
    }

    private ContinuousBounds resolveContinuousBounds(Range range, double currentValue, String attributeName) {
        double min;
        double max;
        double stepSize;

        if (range instanceof FixedContinuousRange fixedRange) {
            min = fixedRange.getMin();
            max = fixedRange.getMax();
            stepSize = fixedRange.getStepSize();
        } else if (range instanceof ParameterizedContinuousRange parameterizedRange) {
            min = currentValue - parameterizedRange.getMin();
            max = currentValue + parameterizedRange.getMax();
            stepSize = parameterizedRange.getStepSize();
        } else {
            throw new IllegalArgumentException("Unsupported continuous range type for attribute " + attributeName);
        }

        if (min > max) {
            throw new IllegalArgumentException("Continuous range min > max for attribute " + attributeName);
        }
        if (!(stepSize > 0.0d)) {
            throw new IllegalArgumentException("Continuous range stepSize must be > 0 for attribute " + attributeName);
        }

        return new ContinuousBounds(min, max, stepSize);
    }

    private void collectContinuousSweep(
            List<PossibleValue> possibleValues,
            double currentValue,
            double min,
            double max,
            double stepSize,
            int direction,
            EDataType dataType,
            double tolerance) {

        long stepIndex = 1L;
        while (true) {
            double relativeOffset = direction * stepIndex * stepSize;
            double candidate = currentValue + relativeOffset;

            if (direction > 0 && candidate >= max - tolerance) {
                return;
            }
            if (direction < 0 && candidate <= min + tolerance) {
                return;
            }

            if (isWithinBounds(candidate, min, max, tolerance)) {
                addContinuousSample(
                        possibleValues,
                        candidate,
                        continuousRealizationKey(relativeOffset),
                        dataType,
                        tolerance);
            }

            stepIndex++;
        }
    }

    private void addContinuousSample(
            List<PossibleValue> possibleValues,
            double rawValue,
            Object realizationKey,
            EDataType dataType,
            double tolerance) {

        Object castValue = castContinuousValueToAttributeType(rawValue, dataType);
        double comparableValue = ((Number) castValue).doubleValue();

        for (PossibleValue existing : possibleValues) {
            Object existingValue = existing.getValue();
            if (existingValue instanceof Number existingNumber
                    && nearlyEqual(existingNumber.doubleValue(), comparableValue, tolerance)) {
                return;
            }
        }

        possibleValues.add(new PossibleValue(castValue, 0.0f, realizationKey));
    }

    private void collectStringEncodedContinuousSweep(
            List<PossibleValue> possibleValues,
            double currentValue,
            double min,
            double max,
            double stepSize,
            int direction,
            String originalLexeme,
            double tolerance) {

        long stepIndex = 1L;
        while (true) {
            double relativeOffset = direction * stepIndex * stepSize;
            double candidate = currentValue + relativeOffset;

            if (direction > 0 && candidate >= max - tolerance) {
                return;
            }
            if (direction < 0 && candidate <= min + tolerance) {
                return;
            }

            if (isWithinBounds(candidate, min, max, tolerance)) {
                addStringEncodedContinuousSample(
                        possibleValues,
                        candidate,
                        continuousRealizationKey(relativeOffset),
                        originalLexeme,
                        tolerance);
            }

            stepIndex++;
        }
    }

    private void addStringEncodedContinuousSample(
            List<PossibleValue> possibleValues,
            double rawValue,
            Object realizationKey,
            String originalLexeme,
            double tolerance) {

        String encodedValue = formatStringEncodedNumericValue(rawValue, originalLexeme);
        double comparableValue = Double.parseDouble(encodedValue);

        for (PossibleValue existing : possibleValues) {
            Object existingValue = existing.getValue();
            if (existingValue instanceof String existingString
                    && nearlyEqual(Double.parseDouble(existingString), comparableValue, tolerance)) {
                return;
            }
        }

        possibleValues.add(new PossibleValue(encodedValue, 0.0f, realizationKey));
    }

    private ResolvedUncertaintyDimension buildResolvedDimension(
            EAttribute attribute,
            List<PossibleValue> possibleValues) {

        return new ResolvedUncertaintyDimension(
                attribute.getName(),
                attribute.getEAttributeType().getInstanceClass(),
                normalizePossibleValues(possibleValues)
        );
    }

    private List<PossibleValue> normalizePossibleValues(List<PossibleValue> possibleValues) {
        float singleValueProbability = 1.0f / possibleValues.size();
        List<PossibleValue> normalizedValues = new ArrayList<>(possibleValues.size());
        for (PossibleValue value : possibleValues) {
            normalizedValues.add(new PossibleValue(
                    value.getValue(),
                    singleValueProbability,
                    value.getRealizationKey()));
        }
        return normalizedValues;
    }

    private boolean isWholeNumberType(EDataType dataType) {
        Class<?> cls = instanceClass(dataType);
        return cls == int.class || cls == Integer.class
                || cls == long.class || cls == Long.class;
    }

    private boolean isFloatingType(EDataType dataType) {
        Class<?> cls = instanceClass(dataType);
        return cls == float.class || cls == Float.class
                || cls == double.class || cls == Double.class;
    }

    private boolean isBooleanType(EDataType dataType) {
        Class<?> cls = instanceClass(dataType);
        return cls == boolean.class || cls == Boolean.class;
    }

    private boolean isStringType(EDataType dataType) {
        Class<?> cls = instanceClass(dataType);
        return cls == String.class;
    }

    private StringEncodedNumericAttribute parseStringEncodedNumericAttribute(Object currentValue) {
        if (!(currentValue instanceof String currentString) || currentString.isBlank()) {
            return null;
        }
        try {
            return new StringEncodedNumericAttribute(Double.parseDouble(currentString), currentString);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private Class<?> instanceClass(EDataType dataType) {
        return dataType.getInstanceClass();
    }

    private boolean isWithinBounds(double value, double min, double max, double tolerance) {
        return value >= min - tolerance && value <= max + tolerance;
    }

    private boolean nearlyEqual(double left, double right, double tolerance) {
        return Math.abs(left - right) <= tolerance;
    }

    private boolean containsStringChoice(List<PossibleValue> possibleValues, String candidate) {
        for (PossibleValue existing : possibleValues) {
            if (candidate.equals(existing.getValue())) {
                return true;
            }
        }
        return false;
    }

    private boolean matchesRepresentation(
            Effect effect,
            UncertaintyDomain uncertaintyDomain,
            StructuralEffectTypeRepresentation expectedRepresentation) {

        StructuralEffectTypeRepresentation actualRepresentation = effect.getRepresentation();
        if (actualRepresentation == expectedRepresentation) {
            return true;
        }

        if (!effect.eIsSet(UncertaintyPackage.Literals.EFFECT__REPRESENTATION)) {
            return inferredRepresentation(uncertaintyDomain) == expectedRepresentation;
        }

        return false;
    }

    private StructuralEffectTypeRepresentation inferredRepresentation(UncertaintyDomain uncertaintyDomain) {
        if (uncertaintyDomain instanceof FixedContinuousRange
                || uncertaintyDomain instanceof ParameterizedContinuousRange) {
            return StructuralEffectTypeRepresentation.CONTINOUS;
        }
        return StructuralEffectTypeRepresentation.DISCRETE;
    }

    private String formatStringEncodedNumericValue(double value, String originalLexeme) {
        String formatted = java.math.BigDecimal.valueOf(value)
                .setScale(5, java.math.RoundingMode.HALF_UP)
                .stripTrailingZeros()
                .toPlainString();
        if ("-0".equals(formatted) || "-0.0".equals(formatted)) {
            return "0";
        }
        return formatted;
    }

    private double continuousTolerance(double... values) {
        double maxMagnitude = 1.0d;
        for (double value : values) {
            maxMagnitude = Math.max(maxMagnitude, Math.abs(value));
        }
        return CONTINUOUS_COMPARISON_EPSILON * maxMagnitude;
    }

    private Object continuousRealizationKey(double relativeOffset) {
        return Long.valueOf(Math.round(relativeOffset * CONTINUOUS_REALIZATION_KEY_SCALE));
    }

    private Object castAbsoluteDiscreteValueToAttributeType(long value, EDataType dataType) {
        Class<?> cls = instanceClass(dataType);

        if (cls == int.class || cls == Integer.class) {
            return (int) value;
        }
        if (cls == long.class || cls == Long.class) {
            return value;
        }
        if (cls == float.class || cls == Float.class) {
            return (float) value;
        }
        if (cls == double.class || cls == Double.class) {
            return (double) value;
        }

        throw new IllegalArgumentException("Unsupported discrete attribute type: " + dataType.getName());
    }

    private Object castShiftedDiscreteValueToAttributeType(Number currentValue, long offset, EDataType dataType) {
        Class<?> cls = instanceClass(dataType);

        if (cls == int.class || cls == Integer.class) {
            return currentValue.intValue() + (int) offset;
        }
        if (cls == long.class || cls == Long.class) {
            return currentValue.longValue() + offset;
        }
        if (cls == float.class || cls == Float.class) {
            return currentValue.floatValue() + (float) offset;
        }
        if (cls == double.class || cls == Double.class) {
            return currentValue.doubleValue() + (double) offset;
        }

        throw new IllegalArgumentException("Unsupported discrete attribute type: " + dataType.getName());
    }

    private Object castContinuousValueToAttributeType(double value, EDataType dataType) {
        Class<?> cls = instanceClass(dataType);

        if (cls == float.class || cls == Float.class) {
            return (float) value;
        }
        if (cls == double.class || cls == Double.class) {
            return value;
        }

        throw new IllegalArgumentException("Unsupported continuous attribute type: " + dataType.getName());
    }

    private record ContinuousBounds(double min, double max, double stepSize) {
    }

    private record StringEncodedNumericAttribute(double numericValue, String originalLexeme) {
    }
}
