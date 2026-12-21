<#-- Shared macros for the C layer templates. -->

<#-- C parameter list of a bound function -->
<#macro params f>${paramList(f)}</#macro>
<#function paramList f>
  <#local out = []>
  <#if f.instance><#local out = out + [f.constMethod?then("const ", "") + f.owner.CName + "* self"]></#if>
  <#list f.params as p><#local out = out + [p.type.CType + " " + p.name]></#list>
  <#return out?has_content?then(out?join(", "), "void")>
</#function>

<#-- C return type of a bound function -->
<#function ret f><#return f.constructor?then(f.owner.CName + "*", f.returnType.CType)></#function>

<#-- documentation block -->
<#macro doc f indent="">
<#if f.cdoc?has_content || f.cppSignature?has_content>
${indent}/**
<#list f.cdoc?split("\n") as line><#if line?has_content>
${indent} * ${line}
</#if></#list>
${indent} * C++: ${f.cppSignature?replace("*/", "* /")}
${indent} */
</#if>
</#macro>

<#-- C++ expression converting a C argument into the C++ argument -->
<#function arg p>
  <#local t = p.type>
  <#switch t.categoryName>
    <#case "PRIM"><#return "static_cast<" + t.cppType + ">(" + p.name + ")">
    <#case "PRIM_OUT"><#return "occjfx_t_" + p.name>
    <#case "ENUM"><#return "static_cast<" + t.cppType + ">(" + p.name + ")">
    <#case "CLASS">
      <#local cq = t.constPointer?then("const ", "")>
      <#if t.indirection == "PTR" || t.indirection == "CONST_PTR">
        <#return "reinterpret_cast<" + cq + t.cppType + "*>(" + p.name + ")">
      <#else>
        <#return "*reinterpret_cast<" + cq + t.cppType + "*>(" + p.name + ")">
      </#if>
    <#case "HANDLE"><#return "occ::handle<" + t.cppType + ">(reinterpret_cast<" + t.cppType + "*>(" + p.name + "))">
    <#case "CSTRING"><#return p.name>
    <#case "ASCII_STRING"><#return "TCollection_AsciiString(" + p.name + " != nullptr ? " + p.name + " : \"\")">
    <#case "EXTENDED_STRING"><#return "TCollection_ExtendedString(" + p.name + " != nullptr ? " + p.name + " : \"\", true)">
  </#switch>
  <#stop "unknown parameter category " + t.categoryName>
</#function>

<#-- the C++ call expression -->
<#function call f>
  <#local args = []>
  <#list f.params as p><#local args = args + [arg(p)]></#list>
  <#local a = args?join(", ")>
  <#if f.constructor><#return "new " + f.owner.name + "(" + a + ")"></#if>
  <#if f.static><#return f.owner.name + "::" + f.cppName + "(" + a + ")"></#if>
  <#return "reinterpret_cast<" + f.constMethod?then("const ", "") + f.owner.name + "*>(self)->" + f.cppName + "(" + a + ")">
</#function>

<#-- statement(s) returning the C value for a C++ expression -->
<#function returnStmt t expr>
  <#switch t.categoryName>
    <#case "VOID"><#return expr + ";">
    <#case "PRIM"><#return "return static_cast<" + t.CType + ">(" + expr + ");">
    <#case "ENUM"><#return "return static_cast<int32_t>(" + expr + ");">
    <#case "CSTRING"><#return "return " + expr + ";">
    <#case "ASCII_STRING"><#return "return occjfx::dup_string((" + expr + ").ToCString());">
    <#case "EXTENDED_STRING"><#return "return occjfx::dup_string(TCollection_AsciiString(" + expr + ").ToCString());">
    <#case "HANDLE">
      <#return "const occ::handle<" + t.cppType + ">& occjfx_h = " + expr + ";\n    " + t.cppType
        + "* occjfx_p = occjfx_h.get();\n    if (occjfx_p != nullptr)\n    {\n      occjfx_p->IncrementRefCounter();\n    }\n    return reinterpret_cast<"
        + t.CType + ">(occjfx_p);">
    <#case "CLASS">
      <#if t.ownershipName == "OWNED">
        <#return "return reinterpret_cast<" + t.CType + ">(new " + t.cppType + "(" + expr + "));">
      <#elseif t.indirection == "PTR" || t.indirection == "CONST_PTR">
        <#return "return reinterpret_cast<" + t.CType + ">(const_cast<" + t.cppType + "*>(" + expr + "));">
      <#else>
        <#return "return reinterpret_cast<" + t.CType + ">(const_cast<" + t.cppType + "*>(&(" + expr + ")));">
      </#if>
  </#switch>
  <#stop "unknown return category " + t.categoryName>
</#function>
