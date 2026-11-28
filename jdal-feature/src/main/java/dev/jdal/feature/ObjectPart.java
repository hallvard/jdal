package dev.jdal.feature;

/** A member of an embedded object: a field's value or a nested object. */
public sealed interface ObjectPart permits ObjectDefn, ObjectDefn.Member {
  String name();
}
