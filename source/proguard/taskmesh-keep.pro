-dontshrink
-dontoptimize
-dontusemixedcaseclassnames
-ignorewarnings
-dontnote
-dontwarn

-keepattributes Signature,Exceptions,InnerClasses,EnclosingMethod,*Annotation*,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,RuntimeVisibleTypeAnnotations,AnnotationDefault,MethodParameters

-keep class com.palmyralabs.taskmesh.api.** { *; }
-keep class com.palmyralabs.taskmesh.exception.** { *; }
-keep class com.palmyralabs.taskmesh.spi.** { *; }

-keep interface com.palmyralabs.taskmesh.engine.TaskMeshEngine { *; }

-keep class com.palmyralabs.taskmesh.max.starter.TaskmeshJpaAutoConfiguration { *; }
-keep class com.palmyralabs.taskmesh.max.starter.TaskmeshEngineAutoConfiguration { *; }
-keep class com.palmyralabs.taskmesh.premium.PremiumPressureAutoConfiguration { *; }
-keep class com.palmyralabs.taskmesh.pressure.starter.PressureTrackerAutoConfiguration { *; }
-keep class com.palmyralabs.taskmesh.pressure.starter.BasicPressureAutoConfiguration { *; }
-keep class com.palmyralabs.taskmesh.pressure.starter.PressureRolesAutoConfiguration { *; }
-keep class com.palmyralabs.taskmesh.standard.StandardPressureAutoConfiguration { *; }

-keep class com.palmyralabs.taskmesh.starter.TaskmeshProperties { *; }
-keep class com.palmyralabs.taskmesh.starter.TaskmeshProperties$* { *; }

-keep class com.palmyralabs.taskmesh.max.jpa.entity.** { *; }
-keep interface com.palmyralabs.taskmesh.max.jpa.repository.** { *; }
-keep class com.palmyralabs.taskmesh.max.jpa.repository.** { *; }

-keepclassmembers enum com.palmyralabs.taskmesh.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
    *;
}

-keepclassmembers class com.palmyralabs.taskmesh.** {
    @org.springframework.context.annotation.Bean <methods>;
    @org.springframework.beans.factory.annotation.Autowired <methods>;
    @org.springframework.beans.factory.annotation.Autowired <fields>;
}

-keepclassmembers class * {
    @jakarta.annotation.PostConstruct <methods>;
    @jakarta.annotation.PreDestroy <methods>;
    @org.springframework.scheduling.annotation.Scheduled <methods>;
    @jakarta.persistence.PrePersist <methods>;
    @jakarta.persistence.PreUpdate <methods>;
    @jakarta.persistence.PostLoad <methods>;
}
