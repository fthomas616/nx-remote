# NX500 Remote Viewfinder protocol (from decompiled Samsung Camera Manager)
1. HEAD /mode/control -> camera TCP 7788 (UA SEC_MODE_<id>, NTS alive, HOST-Mac/Address/port, Access-Method manual, CALLBACK http://phone:7789/eventCallback). Reply: Operation-Mode: RVF. Phone must answer callback 200 OK on 7789-7793.
2. UPnP control point (CyberGarage): SSDP M-SEARCH ssdp:all to 239.255.255.250:1900 (MX 3, repeated every 1s); also listens for NOTIFY. Needs multicast on the camera AP link.
3. Device description fetch (LOCATION from SSDP reply) sent with User-Agent SEC_RVF_ML_<phone number or wifi MAC> and Access-Method: manual.
4. Pick device type containing MediaServer; subscribe (GENA) to ContentDirectory service. NOTIFY NT ConnectionManager/ContentDirectory byebye = camera ending session.
5. SOAP actions: GetDeviceConfiguration (returns StreamUrl: QualityHighUrl/QualityLowUrl, ranges, current settings), SetOperationState(StateEvent), Shot(REQUESTIMAGE), ZoomIN/OUT, StartZoom/StopZoom(ZoomDirection), SetZoom(ZOOMLEVEL), AF, MultiAF, TouchAF, SetShutterSpeed/Aperture/EV/ISO/WB/Metering/AFMode/AFArea/Drive/DialMode/Flash(FLASHMODE)/Quality/Resolution, StartRecord/StopRecord, SetStreamQuality(Quality), Browse.
6. Events (GENA): RVF_ZOOM, RVF_FLASH_STATUS, RVF_FOCUS_STATUS, RVF_SHUTTER_SPEED/APERTURE/EV_SETUP_VALUE, RVF_REMAIN_SHOT_COUNT_VALUE, RVF_LAST_PHOTO_URL_VALUE, OperationState...
7. Live view: URL from StreamUrl; old app runs ffplay -f avi|mp4 <url> (live streaming, no audio). 5 s connect timeout then app closes.
Unknown: exact SetOperationState values, SSDP behaviour on camera AP, whether camera needs SSDP search within a few seconds of join (likely the drop cause).
