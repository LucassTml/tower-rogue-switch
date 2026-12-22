#!/bin/sh
# Fetches the converter's declared dependencies from Maven Central and checks their published SHA-1.
cd "$(dirname "$0")/../jars"; B=https://repo1.maven.org/maven2
for p in org/ow2/asm/asm/9.7/asm-9.7 org/ow2/asm/asm-tree/9.7/asm-tree-9.7 org/ow2/asm/asm-analysis/9.7/asm-analysis-9.7 org/ow2/asm/asm-util/9.7/asm-util-9.7 org/ow2/asm/asm-commons/9.7/asm-commons-9.7 \
 org/json/json/20220320/json-20220320 net/sourceforge/argparse4j/argparse4j/0.9.0/argparse4j-0.9.0 io/github/classgraph/classgraph/4.8.151/classgraph-4.8.151 \
 com/github/javaparser/javaparser-core/3.24.9/javaparser-core-3.24.9 com/github/javaparser/javaparser-symbol-solver-core/3.24.9/javaparser-symbol-solver-core-3.24.9 \
 org/javassist/javassist/3.29.0-GA/javassist-3.29.0-GA com/google/guava/guava/31.1-jre/guava-31.1-jre com/google/code/findbugs/jsr305/3.0.2/jsr305-3.0.2 com/github/tommyettinger/regexodus/0.1.14/regexodus-0.1.14; do
 ( f=$(basename $p).jar; curl -sfLO $B/$p.jar && [ "$(curl -sf $B/$p.jar.sha1 | cut -c1-40)" = "$(sha1sum $f | cut -c1-40)" ] && echo "ok $f" || echo "FAILED $f" ) &
done; wait
