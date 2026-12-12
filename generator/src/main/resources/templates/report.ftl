occjfx binding report
=====================
classes:   ${b.classes?size?c}
enums:     ${b.enums?size?c}
functions: ${b.functionCount?c}
skipped:   ${b.skipped?size?c}

Bound classes
-------------
<#list b.classes as c>
${c.name?right_pad(40)} ${c.constructors?size?c} ctors, ${c.methods?size?c} methods<#if c.transient>, transient</#if><#if c.javaBase??>, extends ${c.javaBase.name}</#if>
</#list>

Skipped declarations
--------------------
<#list b.skipped as s>
${s.owner}: ${s.member}
    -> ${s.reason}
</#list>
