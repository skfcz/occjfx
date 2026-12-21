<#-- Shared macros for the Java (FFM) templates. -->
<#assign primLayout = {"boolean":"JAVA_BOOLEAN", "byte":"JAVA_BYTE", "char":"JAVA_CHAR", "short":"JAVA_SHORT",
                       "int":"JAVA_INT", "long":"JAVA_LONG", "float":"JAVA_FLOAT", "double":"JAVA_DOUBLE"}>

<#-- FunctionDescriptor of the C function -->
<#function descriptor f>
  <#local args = []>
  <#if f.instance><#local args = args + ["ADDRESS"]></#if>
  <#list f.params as p><#local args = args + [p.type.ffmLayout]></#list>
  <#if f.constructor>
    <#return "FunctionDescriptor.of(" + (["ADDRESS"] + args)?join(", ") + ")">
  <#elseif f.returnType.void>
    <#return "FunctionDescriptor.ofVoid(" + args?join(", ") + ")">
  <#else>
    <#return "FunctionDescriptor.of(" + ([f.returnType.ffmLayout] + args)?join(", ") + ")">
  </#if>
</#function>

<#-- Java parameter declarations -->
<#function jparams f>
  <#local out = []>
  <#list f.params as p><#local out = out + [p.type.javaType + " " + p.name]></#list>
  <#return out?join(", ")>
</#function>

<#-- Java expression passed to invokeExact for a parameter -->
<#function jarg p>
  <#local t = p.type>
  <#switch t.categoryName>
    <#case "PRIM"><#return p.name>
    <#case "PRIM_OUT"><#return p.name + "$">
    <#case "ENUM"><#return p.name + ".value()">
    <#case "CLASS"><#return t.nullable?then("Native.ptr(" + p.name + ")", "Native.ref(" + p.name + ", \"" + p.name + "\")")>
    <#case "HANDLE"><#return "Native.ptr(" + p.name + ")">
    <#case "CSTRING"><#return "Native.cstring(arena$, " + p.name + ")">
    <#case "ASCII_STRING"><#return "Native.cstring(arena$, " + p.name + ")">
    <#case "EXTENDED_STRING"><#return "Native.cstring(arena$, " + p.name + ")">
  </#switch>
  <#stop "unknown parameter category " + t.categoryName>
</#function>

<#-- Java expression converting the raw result r$ -->
<#function wrap f>
  <#local t = f.returnType>
  <#switch t.categoryName>
    <#case "PRIM"><#return "r$">
    <#case "ENUM"><#return t.javaType + ".fromValue(r$)">
    <#case "CSTRING"><#return "Native.string(r$)">
    <#case "ASCII_STRING"><#return "Native.stringAndFree(r$)">
    <#case "EXTENDED_STRING"><#return "Native.stringAndFree(r$)">
    <#case "HANDLE"><#return t.javaType + ".fromOwned(r$)">
    <#case "CLASS">
      <#if t.ownershipName == "OWNED"><#return t.javaType + ".fromOwned(r$)">
      <#else><#return t.javaType + ".fromBorrowed(r$, " + f.instance?then("this", "null") + ")">
      </#if>
  </#switch>
  <#stop "unknown return category " + t.categoryName>
</#function>

<#-- body of a method calling the native function (constructors return the raw pointer) -->
<#macro invoke f>
  <#local args = []>
  <#if f.instance><#local args = args + ["address()"]></#if>
  <#list f.params as p><#local args = args + [jarg(p)]></#list>
  <#local outs = f.params?filter(p -> p.type.categoryName == "PRIM_OUT")>
        try<#if f.needsArena> (Arena arena$ = Arena.ofConfined())</#if> {
<#list outs as p>
            MemorySegment ${p.name}$ = arena$.allocate(${primLayout[p.type.javaType?remove_ending("[]")]});
            ${p.name}$.set(${primLayout[p.type.javaType?remove_ending("[]")]}, 0, ${p.name}[0]);
</#list>
<#if f.constructor>
            MemorySegment r$ = (MemorySegment) Fn.${f.handleName}.invokeExact(${args?join(", ")});
<#elseif f.returnType.void>
            Fn.${f.handleName}.invokeExact(${args?join(", ")});
<#else>
            ${f.returnType.javaRaw} r$ = (${f.returnType.javaRaw}) Fn.${f.handleName}.invokeExact(${args?join(", ")});
</#if>
            Native.check();
<#list outs as p>
            ${p.name}[0] = ${p.name}$.get(${primLayout[p.type.javaType?remove_ending("[]")]}, 0);
</#list>
<#if f.constructor>
            return r$;
<#elseif !f.returnType.void>
            return ${wrap(f)};
</#if>
        } catch (Throwable t$) {
            throw Native.rethrow(t$);
        }
</#macro>

<#-- Javadoc of a function -->
<#macro javadoc f>
    /**
<#list f.javadoc?split("\n") as line><#if line?has_content>
     * ${line}
</#if></#list>
     * <p>
     * C++: {@code ${f.cppSignature?replace("&", "&amp;")?replace("@", "&#64;")?replace("*/", "*&#47;")?replace("{", "&#123;")?replace("}", "&#125;")}}
     */
</#macro>
