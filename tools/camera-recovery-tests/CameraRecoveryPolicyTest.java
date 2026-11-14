package com.s24film.camera;
public final class CameraRecoveryPolicyTest {
 static void eq(long actual,long expected) { if(actual!=expected) throw new AssertionError(actual+" != "+expected); }
 public static void main(String[] args) {
  CameraRecoveryPolicy p=new CameraRecoveryPolicy();
  eq(p.nextDelay(0),2000); eq(p.nextDelay(2000),4000); eq(p.nextDelay(6000),8000);
  eq(p.nextDelay(14000),-1); eq(p.nextDelay(300000),-1);
  p.frameReceived(400000); p.frameReceived(409999); eq(p.nextDelay(409999),-1);
  p.frameReceived(410000); p.frameReceived(420000); eq(p.nextDelay(420000),2000);
  p.reset(); eq(p.nextDelay(0),2000);
  eq(CameraRecoveryPolicy.stallTimeout(10000000,false),9000);
  eq(CameraRecoveryPolicy.stallTimeout(10000000,true),4500);
  eq(CameraRecoveryPolicy.stallTimeout(30000000000L,true),92000);
  eq(CameraRecoveryPolicy.stallTimeout(0,true),4500);
  System.out.println("Camera recovery policy: 12 checks passed");
 }
}
