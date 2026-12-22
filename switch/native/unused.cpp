// Parts of Java's library the game never reaches but its tables still name.
#include "java/lang/UnsupportedOperationException.h"
#include "java/util/zip/ZipFile.h"
#include "java/lang/reflect/Proxy.h"

static void no(jcontext ctx) {
    constructAndThrow<&class_java_lang_UnsupportedOperationException, init_java_lang_UnsupportedOperationException>(ctx);
}

extern "C" {

jlong SM_java_util_zip_ZipFile_open_java_lang_String_java_util_ArrayList_R_long(jcontext ctx, jobject, jobject) { no(ctx); return 0; }
jlong SM_java_util_zip_ZipFile_openEntry_long_java_lang_String_R_long(jcontext ctx, jlong, jobject) { no(ctx); return 0; }
jint SM_java_util_zip_ZipFile_readEntry_long_R_int(jcontext ctx, jlong) { no(ctx); return 0; }
void SM_java_util_zip_ZipFile_closeEntry_long(jcontext ctx, jlong) { no(ctx); }
void SM_java_util_zip_ZipFile_close0_long(jcontext ctx, jlong) { no(ctx); }
jobject SM_java_lang_reflect_Proxy_getProxyClass_java_lang_ClassLoader_Array1_java_lang_Class_R_java_lang_Class(jcontext ctx, jobject, jobject) { no(ctx); return nullptr; }

}
