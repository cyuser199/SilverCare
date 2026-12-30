package com.silvercare.user;

/** 仅供受信任的服务端适配器调用。owner 必须来自会话，不接受模型或表单提供的身份。 */
public interface FamilyAccess {
    boolean mayNotify(String owner, long familyId);
}
