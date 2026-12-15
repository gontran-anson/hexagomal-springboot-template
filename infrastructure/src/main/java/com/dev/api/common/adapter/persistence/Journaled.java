package com.dev.api.common.adapter.persistence;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Sur une entité : chaque création, modification et suppression est notée dans {@code change_log} ({@link ChangeLog}). */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface Journaled {
}
