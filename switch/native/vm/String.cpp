#include "java/lang/String.h"
#include "java/lang/CharSequence.h"

#include <cstring>
#include <string>

std::u16string utf16(const char *s, size_t length);
std::string utf8(const char16_t *s, size_t length);

extern "C" {

jobject SM_java_lang_String_bytesToChars_Array1_byte_int_int_java_lang_String_R_Array1_char(jcontext ctx, jobject bytesObj, jint offset, jint length, jobject encodingObj) {
    // Todo: Respect encoding
    auto bytes = (jarray) NULL_CHECK(bytesObj);
    if (length > bytes->length - offset or offset < 0 or length < 0)
        throwIndexOutOfBounds(ctx);
    if (length == 0)
        return (jobject) createArray(ctx, &class_char, 0);
    auto data = (char *)bytes->data + offset;
    auto string = utf16(data, length);
    auto array = createArray(ctx, &class_char, (int) string.length());
    memcpy(array->data, string.data(), string.length() * 2);
    return (jobject) array;
}

jobject M_java_lang_String_getBytes_java_lang_String_R_Array1_byte(jcontext ctx, jobject self, jobject encodingObj) {
    // Todo: Respect encoding
    auto charArray = (jarray)((java_lang_String *) NULL_CHECK(self))->F_value;
    if (charArray->length == 0)
        return (jobject) createArray(ctx, &class_byte, 0);
    auto data = (char16_t *)charArray->data;
    auto string = utf8(data, charArray->length);
    auto array = createArray(ctx, &class_byte, (int) string.length());
    memcpy(array->data, string.data(), string.length());
    return (jobject) array;
}

jbool M_java_lang_String_equals_java_lang_Object_R_boolean(jcontext ctx, jobject self, jobject other) {
    auto string = (jstring) NULL_CHECK(self);
    if (other == self)
        return true;
    if (!isInstance(ctx, other, &class_java_lang_String))
        return false;
    auto otherString = (jstring) other;
    if (otherString->F_count != string->F_count)
        return false;
    return !std::memcmp(jarray(otherString->F_value)->data, jarray(string->F_value)->data, sizeof(jchar) * string->F_count);
}

jbool M_java_lang_String_equalsIgnoreCase_java_lang_String_R_boolean(jcontext ctx, jobject self, jobject other) {
    auto string = (jstring) NULL_CHECK(self);
    // Todo: Supposed to throw NPE?
    // Todo: Support more than ascii?
    // Todo: Redo using C++ algorithm
    if (self == other)
        return true;
    if (!isInstance(ctx, other, &class_java_lang_String))
        return false;
    auto otherString = (jstring) other;
    if (string->F_count != otherString->F_count)
        return false;
    auto *array = (jchar *) jarray(string->F_value)->data;
    auto *otherArray = (jchar *) jarray(otherString->F_value)->data;
    for (int i = 0; i < string->F_count; i++) {
        jchar c1 = array[i];
        jchar c2 = otherArray[i];
        if ('A' <= c1 and c1 <= 'Z')
            c1 += 'a' - 'A';
        if ('A' <= c2 and c2 <= 'Z')
            c2 += 'a' - 'A';
        if (c1 != c2)
            return false;
    }
    return true;
}

jint M_java_lang_String_hashCode_R_int(jcontext ctx, jobject self) {
    auto string = (jstring) NULL_CHECK(self);
    if (string->F_hashCode == 0) {
        jint hash = 0;
        auto *array = (jchar *) jarray(string->F_value)->data;
        for (int i = 0; i < string->F_count; i++)
            hash = (jint) (31u * (uint32_t) hash + array[i]);
        string->F_hashCode = hash; // Only the finished value, other threads may be reading
    }
    return string->F_hashCode;
}

jobject M_java_lang_String_toString_R_java_lang_String(jcontext ctx, jobject self) {
    return self;
}

void M_java_lang_String_finalize(jcontext ctx, jobject self) {
    delete[] (char *) jstring(self)->F_nativeString;
    jstring(self)->F_nativeString = 0;
}

}
